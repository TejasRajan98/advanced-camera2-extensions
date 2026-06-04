/*
 * Copyright (C) 2021 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.example.android.camera2.extensions.fragments

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.camera2.*
import android.hardware.camera2.CameraExtensionSession.StillCaptureLatency
import android.hardware.camera2.params.ExtensionSessionConfiguration
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.Image
import android.media.ImageReader
import android.media.MediaRecorder
import android.media.MediaCodecInfo
import android.net.Uri
import android.os.*
import android.util.Log
import android.util.Size
import android.view.*
import android.widget.Toast
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.example.android.camera.utils.YuvToRgbConverter
import com.example.android.camera2.extensions.R
import com.example.android.camera2.extensions.ZoomUtil
import com.example.android.camera2.extensions.ui.CameraScreen
import com.example.android.camera2.extensions.utils.MediaSaver
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.stream.Collectors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

private const val PROGRESS_STATE_DONE = 0
private const val PROGRESS_STATE_HOLD_STILL = 1
private const val PROGRESS_STATE_STILL_PROCESSING = 2

class CameraFragment : Fragment(), TextureView.SurfaceTextureListener {

  private val args: CameraFragmentArgs by navArgs()

  private val cameraManager: CameraManager by lazy {
    val context = requireContext().applicationContext
    context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
  }

  private lateinit var stillImageReader: ImageReader
  private lateinit var previewSurface: Surface
  private lateinit var previewSize: Size
  private lateinit var extensionCharacteristics: CameraExtensionCharacteristics
  private lateinit var characteristics: CameraCharacteristics
  
  private var restartPreview = false
  private var currentExtension = -1
  private var currentExtensionIdx = -1
  private lateinit var cameraExtensionSession: CameraExtensionSession
  private lateinit var cameraDevice: CameraDevice
  
  private var zoomRatio: Float = ZoomUtil.minZoom()
  private var isExtensionStrengthAvailable = false
  private var extensionStrength = -1
  private var isPostviewAvailable = false
  private var isCaptureProcessProgressAvailable = false
  private var postviewImageReader: ImageReader? = null
  private var progressInfoScheduledFuture: ScheduledFuture<*>? = null
  private var progressState = PROGRESS_STATE_DONE
  private var stillCaptureLatency: StillCaptureLatency? = null
  private var progressStartTimestampMs: Long = 0
  private var captureProcessingProgress = -1
  private var lensFacing = CameraCharacteristics.LENS_FACING_BACK
  private var orientationEventListener: OrientationEventListener? = null
  private var deviceOrientation = 0

  // Phase 2 state variables
  private var cameraMode = "PHOTO" // "PHOTO" vs "VIDEO"
  private val cameraModeState = mutableStateOf("PHOTO")
  private var isRecording = false
  private val isRecordingState = mutableStateOf(false)
  private var recordingTime = "00:00"
  private val recordingTimeState = mutableStateOf("00:00")
  private var exposureValue = 0
  private val exposureValueState = mutableStateOf(0)
  private var exposureRangeMin = 0
  private val exposureRangeMinState = mutableStateOf(0)
  private var exposureRangeMax = 0
  private val exposureRangeMaxState = mutableStateOf(0)
  private var isExposureSupported = false
  private val isExposureSupportedState = mutableStateOf(false)

  // Phase 7 Dynamic Dynamic Range (HDR Video)
  private var isHdrVideoSupported = false
  private val isHdrVideoSupportedState = mutableStateOf(false)
  private val isHdrVideoEnabledState = mutableStateOf(true) // Default to true if supported


  private var mediaRecorder: MediaRecorder? = null
  private var currentVideoFile: File? = null
  private var recordingTimerHandler: Handler? = null
  private var recordingSecondsCount = 0
  private var cameraCaptureSession: CameraCaptureSession? = null // for standard video session
  private var isVideoSessionActive = false

  // Jetpack Compose states for reactive UI bindings
  private val zoomRatioState = mutableStateOf(ZoomUtil.minZoom())
  private val extensionStrengthState = mutableStateOf(-1)
  private val captureStateNameState = mutableStateOf("")
  private val progressPercentState = mutableStateOf(-1)
  private val remainingLatencyMsState = mutableStateOf(0L)
  private val lastThumbnailUriState = mutableStateOf<Uri?>(null)
  
  private val currentExtensionNameState = mutableStateOf("")
  private val isExtensionStrengthAvailableState = mutableStateOf(false)
  private val isPostviewAvailableState = mutableStateOf(false)
  private val isCaptureProcessProgressAvailableState = mutableStateOf(false)
  private val activeSizesStringState = mutableStateOf("N/A")
  private val isOisSupportedState = mutableStateOf(false)
  private val activeStabilizationModeState = mutableStateOf("Off")
  private val isStabilizationEnabledState = mutableStateOf(true)

  private val focusPointState = mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
  private val isZoomBadgeVisibleState = mutableStateOf(false)
  private val zoomBadgeTimeoutHandler = Handler(Looper.getMainLooper())

  private var textureView: TextureView? = null

  private val tapToFocusGestureDetector by lazy {
    GestureDetector(requireContext(), tapToFocusListener)
  }

  private val scaleGestureDetector by lazy {
    ScaleGestureDetector(requireContext(), scaleGestureListener)
  }

  private val tapToFocusListener = object : GestureDetector.SimpleOnGestureListener() {
    override fun onSingleTapUp(event: MotionEvent): Boolean {
      return tapToFocus(event)
    }
  }

  private val scaleGestureListener = object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
    override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
      if (!hasZoomSupport()) {
        return false
      }
      cancelPendingAutoFocus()
      return true
    }

    override fun onScale(detector: ScaleGestureDetector): Boolean {
      startZoom(detector.scaleFactor)
      return true
    }
  }

  private val tapToFocusTimeoutHandler = Handler(Looper.getMainLooper())

  private val captureCallbacks: CameraExtensionSession.ExtensionCaptureCallback =
    object : CameraExtensionSession.ExtensionCaptureCallback() {
      override fun onCaptureStarted(
        session: CameraExtensionSession, request: CaptureRequest,
        timestamp: Long
      ) {
        Log.v(TAG, "onCaptureStarted ts: $timestamp")
      }

      override fun onCaptureProcessStarted(
        session: CameraExtensionSession,
        request: CaptureRequest
      ) {
        Log.v(TAG, "onCaptureProcessStarted")
        if (request.tag == STILL_CAPTURE_TAG && progressState == PROGRESS_STATE_HOLD_STILL) {
          progressState = PROGRESS_STATE_STILL_PROCESSING
          progressStartTimestampMs = SystemClock.elapsedRealtime()
          requireActivity().runOnUiThread {
            captureStateNameState.value = getString(R.string.state_still_processing)
          }
        }
      }

      override fun onCaptureResultAvailable(
        session: CameraExtensionSession,
        request: CaptureRequest,
        result: TotalCaptureResult
      ) {
        Log.v(TAG, "onCaptureResultAvailable")
        if (request.tag == AUTO_FOCUS_TAG) {
          cameraExtensionSession.stopRepeating()
          val autoFocusRegions = request.get(CaptureRequest.CONTROL_AF_REGIONS)
          submitRequest(
            CameraDevice.TEMPLATE_PREVIEW,
            previewSurface,
            true,
          ) { builder ->
            builder.apply {
              set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
              set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
              set(CaptureRequest.CONTROL_AF_REGIONS, autoFocusRegions)
            }
          }
          queueAutoFocusReset()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
          isExtensionStrengthAvailable && extensionStrength == -1 &&
          result.keys.contains(CaptureResult.EXTENSION_STRENGTH)
        ) {
          result.get(CaptureResult.EXTENSION_STRENGTH)?.let {
            extensionStrength = it
            requireActivity().runOnUiThread {
              extensionStrengthState.value = it
            }
          }
        }
      }

      override fun onCaptureFailed(
        session: CameraExtensionSession,
        request: CaptureRequest
      ) {
        Log.v(TAG, "onCaptureProcessFailed")
        hideCaptureProgressUI()
      }

      override fun onCaptureSequenceCompleted(
        session: CameraExtensionSession,
        sequenceId: Int
      ) {
        Log.v(TAG, "onCaptureProcessSequenceCompleted: $sequenceId")
      }

      override fun onCaptureSequenceAborted(
        session: CameraExtensionSession,
        sequenceId: Int
      ) {
        Log.v(TAG, "onCaptureProcessSequenceAborted: $sequenceId")
        hideCaptureProgressUI()
      }

      override fun onCaptureProcessProgressed(
        session: CameraExtensionSession,
        request: CaptureRequest,
        progress: Int,
      ) {
        captureProcessingProgress = progress
        requireActivity().runOnUiThread {
          progressPercentState.value = progress
        }
        updateProgressInfo()
      }
    }

  private val supportedExtensions = ArrayList<Int>()

  override fun onSurfaceTextureAvailable(
    surfaceTexture: SurfaceTexture,
    width: Int, height: Int
  ) {
    initializeCamera()
  }

  override fun onSurfaceTextureSizeChanged(
    surfaceTexture: SurfaceTexture,
    width: Int, height: Int
  ) {}

  override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
    return true
  }

  override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) {}

  private val storeThread = HandlerThread("StoreThread").apply { start() }
  private val storeHandler = Handler(storeThread.looper)

  override fun onCreateView(
    inflater: LayoutInflater,
    container: ViewGroup?,
    savedInstanceState: Bundle?
  ): View = ComposeView(requireContext()).apply {
    setContent {
      CameraScreen(
        cameraId = args.cameraId,
        jpegR = args.jpegR,
        currentExtensionName = currentExtensionNameState.value,
        onExtensionChange = { cycleExtension() },
        zoomRatio = zoomRatioState.value,
        maxZoom = ZoomUtil.maxZoom(characteristics),
        onZoomChange = { setZoomAbsolute(it) },
        extensionStrength = extensionStrengthState.value,
        isExtensionStrengthAvailable = isExtensionStrengthAvailableState.value,
        onStrengthChange = { setExtensionStrengthValue(it) },
        isPostviewAvailable = isPostviewAvailableState.value,
        isCaptureProcessProgressAvailable = isCaptureProcessProgressAvailableState.value,
        captureStateName = captureStateNameState.value,
        progressPercent = progressPercentState.value,
        estimatedLatencyMs = stillCaptureLatency?.captureLatency ?: 0L,
        remainingLatencyMs = remainingLatencyMsState.value,
        lastThumbnailUri = lastThumbnailUriState.value,
        activeSizesString = activeSizesStringState.value,
        cameraCharacteristics = characteristics,
        onThumbnailClick = { viewLastCapturedPhoto() },
        onCaptureClick = { triggerCapture() },
        onBackClick = { findNavController().navigateUp() },
        
        // Phase 2 parameter pass
        cameraMode = cameraModeState.value,
        onModeChange = { changeCameraMode(it) },
        isRecording = isRecordingState.value,
        recordingTime = recordingTimeState.value,
        exposureValue = exposureValueState.value,
        exposureRangeMin = exposureRangeMinState.value,
        exposureRangeMax = exposureRangeMaxState.value,
        isExposureSupported = isExposureSupportedState.value,
        onExposureChange = { setExposureCompensation(it) },
        isOisSupported = isOisSupportedState.value,
        activeStabilizationMode = activeStabilizationModeState.value,
        isStabilizationEnabled = isStabilizationEnabledState.value,
        onStabilizationToggle = { toggleStabilization() },
        
        isHdrVideoSupported = isHdrVideoSupportedState.value,
        isHdrVideoEnabled = isHdrVideoEnabledState.value,
        onHdrVideoToggle = { toggleHdrVideo() },
        

        
        viewfinderContent = {
          Box(
            modifier = Modifier
              .fillMaxSize()
              .background(Color.Black),
            contentAlignment = Alignment.Center
          ) {
            val aspect = if (cameraModeState.value == "PHOTO") 3f / 4f else 9f / 16f
            Box(
              modifier = Modifier.aspectRatio(aspect),
              contentAlignment = Alignment.Center
            ) {
              AndroidView(
                factory = { ctx ->
                  TextureView(ctx).apply {
                    surfaceTextureListener = this@CameraFragment
                    setOnTouchListener { _, event ->
                      tapToFocusGestureDetector.onTouchEvent(event)
                      scaleGestureDetector.onTouchEvent(event)
                      true
                    }
                    this@CameraFragment.textureView = this
                  }
                },
                modifier = Modifier.fillMaxSize()
              )

              // Dynamic visual Focus Ring HUD overlay
              FocusRingOverlay(focusPoint = focusPointState.value)

              // Transparent glassmorphic zoom multiplier badge
              if (isZoomBadgeVisibleState.value) {
                Box(
                  modifier = Modifier
                    .align(Alignment.Center)
                    .background(
                      color = Color.Black.copy(alpha = 0.5f),
                      shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                  Text(
                    text = "%.1fx".format(zoomRatioState.value),
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                  )
                }
              }
            }
          }
        }
      )
    }
  }

  @SuppressLint("MissingPermission", "ClickableViewAccessibility")
  override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
    super.onViewCreated(view, savedInstanceState)

    extensionCharacteristics = cameraManager.getCameraExtensionCharacteristics(args.cameraId)
    characteristics = cameraManager.getCameraCharacteristics(args.cameraId)
    lensFacing = characteristics[CameraCharacteristics.LENS_FACING]!!

    // Query 10-bit dynamic range profile capabilities (Android 13+)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val profiles = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
      isHdrVideoSupported = profiles?.supportedProfiles?.contains(DynamicRangeProfiles.HLG10) == true
    } else {
      isHdrVideoSupported = false
    }
    isHdrVideoSupportedState.value = isHdrVideoSupported
    isHdrVideoEnabledState.value = isHdrVideoSupported

    // Query stabilization capabilities
    val oisModes = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
    val isOisSupported = oisModes?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
    isOisSupportedState.value = isOisSupported

    val eisModes = characteristics.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
    val hasPreviewStabilization = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            eisModes?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION) == true
    val hasStandardEis = eisModes?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true

    val modeLabel = when {
      isOisSupported && hasPreviewStabilization -> "OIS + Preview EIS"
      isOisSupported && hasStandardEis -> "OIS + Standard EIS"
      hasPreviewStabilization -> "Preview EIS"
      hasStandardEis -> "Standard EIS"
      isOisSupported -> "OIS Only"
      else -> "Off"
    }
    activeStabilizationModeState.value = modeLabel

    if (args.jpegR) {
      for (extension in extensionCharacteristics.supportedExtensions) {
        val jpegRSizes = extensionCharacteristics.getExtensionSupportedSizes(
          extension, ImageFormat.JPEG_R
        )
        if (jpegRSizes.isNotEmpty()) {
          supportedExtensions.add(extension)
        }
      }
    } else {
      supportedExtensions.addAll(extensionCharacteristics.supportedExtensions)
    }

    if (currentExtension == -1) {
      currentExtension = supportedExtensions[0]
      currentExtensionIdx = 0
      refreshStrengthAndCaptureProgressAvailabilityInfo()
      extensionStrength = -1
      extensionStrengthState.value = -1
      currentExtensionNameState.value = getExtensionLabel(currentExtension)
    }

    // Refresh exposure support initially
    refreshExposureSupportInfo()

    // Initialize physical orientation listener to track phone rotation relative to locked UI
    orientationEventListener = object : OrientationEventListener(requireContext()) {
      override fun onOrientationChanged(orientation: Int) {
        if (orientation == ORIENTATION_UNKNOWN) return
        val newRotation = when (orientation) {
          in 45 until 135 -> 90
          in 135 until 225 -> 180
          in 225 until 315 -> 270
          else -> 0
        }
        if (deviceOrientation != newRotation) {
          deviceOrientation = newRotation
          // If we are in video mode and not actively recording, recreate capture session to apply updated orientation surface hint
          if (cameraMode == "VIDEO" && !isRecording) {
            requireActivity().runOnUiThread {
              restartPreview = true
              startPreview()
            }
          }
        }
      }
    }

    // Load initial thumbnail from MediaStore (both images and videos)
    lifecycleScope.launch(Dispatchers.IO) {
      val initialUri = MediaSaver.fetchLastCapturedImageUri(requireContext())
      lastThumbnailUriState.value = initialUri
    }
  }

  private fun cycleExtension() {
    lifecycleScope.launch(Dispatchers.IO) {
      currentExtensionIdx = (currentExtensionIdx + 1) % supportedExtensions.size
      currentExtension = supportedExtensions[currentExtensionIdx]
      refreshStrengthAndCaptureProgressAvailabilityInfo()
      refreshExposureSupportInfo()
      extensionStrength = -1
      requireActivity().runOnUiThread {
        extensionStrengthState.value = -1
        currentExtensionNameState.value = getExtensionLabel(currentExtension)
        restartPreview = true
      }
      try {
        if (::cameraExtensionSession.isInitialized) {
          cameraExtensionSession.stopRepeating()
          cameraExtensionSession.close()
        }
      } catch (e: Exception) {
        Log.e(TAG, "Camera failure when closing camera extension")
      }
    }
  }

  private fun changeCameraMode(newMode: String) {
    if (isRecording) return

    cameraMode = newMode
    cameraModeState.value = newMode
    restartPreview = true
    
    if (newMode == "PHOTO" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      requireActivity().window.colorMode = android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT
    }
    
    refreshExposureSupportInfo()

    lifecycleScope.launch(Dispatchers.IO) {
      try {
        if (newMode == "PHOTO") {
          // Transitioning to Photo mode: shut down standard Capture Session
          cameraCaptureSession?.stopRepeating()
          cameraCaptureSession?.close()
          cameraCaptureSession = null
          isVideoSessionActive = false
        } else {
          // Transitioning to Video mode: shut down Extension session
          if (::cameraExtensionSession.isInitialized) {
            cameraExtensionSession.stopRepeating()
            cameraExtensionSession.close()
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "Clean teardown for mode switch failed, forcing re-init", e)
        startPreview()
      }
    }
  }



  private fun refreshExposureSupportInfo() {
    val min = characteristics[CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE]?.lower ?: 0
    val max = characteristics[CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE]?.upper ?: 0
    var supported = max > min

    if (supported && cameraMode == "PHOTO") {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val keys = extensionCharacteristics.getAvailableCaptureRequestKeys(currentExtension)
        supported = keys.contains(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION)
      } else {
        supported = false
      }
    }

    isExposureSupported = supported
    exposureRangeMin = min
    exposureRangeMax = max

    requireActivity().runOnUiThread {
      isExposureSupportedState.value = isExposureSupported
      exposureRangeMinState.value = exposureRangeMin
      exposureRangeMaxState.value = exposureRangeMax
    }
  }

  private fun setExposureCompensation(evValue: Int) {
    if (!isExposureSupported) return
    exposureValue = evValue
    exposureValueState.value = evValue

    if (cameraMode == "PHOTO") {
      submitRequest(
        CameraDevice.TEMPLATE_PREVIEW,
        previewSurface,
        true,
      ) { builder ->
        builder.apply {
          set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureValue)
        }
      }
    } else {
      submitVideoPreviewRequest()
    }
  }

  private fun setExtensionStrengthValue(strength: Int) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    extensionStrength = strength
    extensionStrengthState.value = strength
    submitRequest(
      CameraDevice.TEMPLATE_PREVIEW,
      previewSurface,
      true,
    ) { builder ->
      builder.apply {
        set(CaptureRequest.EXTENSION_STRENGTH, extensionStrength)
      }
    }
  }

  private fun triggerCapture() {
    if (cameraMode == "PHOTO") {
      lifecycleScope.launch(Dispatchers.IO) {
        clearPendingAutoFocusReset()
        takePicture()
      }
    } else {
      if (isRecording) {
        stopVideoRecording()
      } else {
        startVideoRecording()
      }
    }
  }

  private fun setupMediaRecorder() {
    // Release any existing media recorder first to prevent resource conflicts
    try {
      mediaRecorder?.reset()
      mediaRecorder?.release()
    } catch (e: Exception) {
      Log.e(TAG, "Failed to release existing MediaRecorder", e)
    }
    mediaRecorder = null

    val context = requireContext().applicationContext
    val nextVideoFile = File(
      context.getExternalFilesDir(null),
      "VID_${System.currentTimeMillis()}.mp4"
    )
    currentVideoFile = nextVideoFile

    val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      MediaRecorder(context)
    } else {
      @Suppress("DEPRECATION")
      MediaRecorder()
    }

    val enableHdr = isHdrVideoSupported && isHdrVideoEnabledState.value

    recorder.apply {
      setAudioSource(MediaRecorder.AudioSource.MIC)
      setVideoSource(MediaRecorder.VideoSource.SURFACE)
      setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
      setOutputFile(nextVideoFile.absolutePath)
      
      if (enableHdr) {
        setVideoEncoder(MediaRecorder.VideoEncoder.HEVC)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          setVideoEncodingProfileLevel(
            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
            MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel4
          )
        }
        setVideoEncodingBitRate(15_000_000) // 15 Mbps for 10-bit HEVC HDR
      } else {
        setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        setVideoEncodingBitRate(10_000_000) // 10 Mbps for standard SDR
      }

      setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
      setVideoSize(1920, 1080)
      setVideoFrameRate(30)
      setVideoEncodingBitRate(10_000_000) // 10 Mbps for standard SDR

      // Calculate video orientation hint based on device physical rotation and SENSOR_ORIENTATION
      val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
      val hintOrientation = if (lensFacing == CameraCharacteristics.LENS_FACING_FRONT) {
        (sensorOrientation - deviceOrientation + 360) % 360
      } else {
        (sensorOrientation + deviceOrientation) % 360
      }
      setOrientationHint(hintOrientation)

      prepare()
    }
    mediaRecorder = recorder
  }

  private fun startVideoRecording() {
    try {
      isRecording = true
      isRecordingState.value = true
      submitVideoPreviewRequest()
      mediaRecorder?.start()
      startRecordingTimer()
      requireActivity().runOnUiThread {
        Toast.makeText(requireContext(), "Recording started...", Toast.LENGTH_SHORT).show()
      }
    } catch (e: Exception) {
      Log.e(TAG, "Failed to start video recording", e)
      isRecording = false
      isRecordingState.value = false
      stopRecordingTimer()
    }
  }

  private fun stopVideoRecording() {
    isRecording = false
    isRecordingState.value = false
    stopRecordingTimer()
    try {
      mediaRecorder?.stop()
    } catch (e: Exception) {
      Log.e(TAG, "Failed to cleanly stop MediaRecorder", e)
    }
    mediaRecorder?.reset()
    mediaRecorder?.release()
    mediaRecorder = null

    submitVideoPreviewRequest()

    lifecycleScope.launch(Dispatchers.IO) {
      val file = currentVideoFile
      if (file != null && file.exists()) {
        val uri = MediaSaver.saveVideo(requireContext(), file)
        requireActivity().runOnUiThread {
          if (uri != null) {
            lastThumbnailUriState.value = uri
            Toast.makeText(requireContext(), "Video saved to Gallery!", Toast.LENGTH_SHORT).show()
          } else {
            Toast.makeText(requireContext(), "Failed to save video.", Toast.LENGTH_SHORT).show()
          }
        }
      }
      
      // Setup MediaRecorder for the next clip
      requireActivity().runOnUiThread {
        setupMediaRecorder()
      }
    }
  }

  private fun startRecordingTimer() {
    recordingSecondsCount = 0
    recordingTime = "00:00"
    recordingTimeState.value = "00:00"
    recordingTimerHandler = Handler(Looper.getMainLooper())
    recordingTimerHandler?.postDelayed(object : Runnable {
      override fun run() {
        if (!isRecording) return
        recordingSecondsCount++
        val mins = recordingSecondsCount / 60
        val secs = recordingSecondsCount % 60
        recordingTime = "%02d:%02d".format(mins, secs)
        recordingTimeState.value = recordingTime
        recordingTimerHandler?.postDelayed(this, 1000)
      }
    }, 1000)
  }

  private fun stopRecordingTimer() {
    recordingTimerHandler?.removeCallbacksAndMessages(null)
    recordingTimerHandler = null
  }

  private fun toggleStabilization() {
    if (isRecording) return
    isStabilizationEnabledState.value = !isStabilizationEnabledState.value
    if (cameraMode == "VIDEO") {
      submitVideoPreviewRequest()
    }
  }

  private fun configureVideoStabilization(builder: CaptureRequest.Builder) {
    if (cameraMode != "VIDEO") return

    if (!isStabilizationEnabledState.value) {
      builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
      builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
      return
    }

    // Enable Optical Image Stabilization (OIS) if supported
    val oisModes = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
    if (oisModes?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true) {
      builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON)
    }

    // Enable the best available Electronic Image Stabilization (EIS) / Video Stabilization mode
    val eisModes = characteristics.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
    when {
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
              eisModes?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION) == true -> {
        builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION)
      }
      eisModes?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true -> {
        builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
      }
      else -> {
        builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
      }
    }
  }

  private fun submitVideoPreviewRequest() {
    try {
      val builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
      builder.addTarget(previewSurface)
      if (isRecording) {
        mediaRecorder?.surface?.let { builder.addTarget(it) }
      }
      builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
      if (isExposureSupported && exposureValue != 0) {
        builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureValue)
      }
      configureVideoStabilization(builder)
      cameraCaptureSession?.setRepeatingRequest(
        builder.build(),
        null,
        null
      )
    } catch (e: Exception) {
      Log.e(TAG, "Failed to submit standard video record repeating request", e)
    }
  }

  private fun viewLastCapturedPhoto() {
    val uri = lastThumbnailUriState.value ?: return
    val mimeType = if (uri.toString().contains("video") || uri.toString().contains("Movies")) {
      "video/mp4"
    } else {
      "image/jpeg"
    }
    val intent = Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(uri, mimeType)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
      startActivity(intent)
    } catch (e: Exception) {
      Toast.makeText(requireContext(), "No application found to view media", Toast.LENGTH_SHORT).show()
    }
  }

  private fun refreshStrengthAndCaptureProgressAvailabilityInfo() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      isExtensionStrengthAvailable =
        extensionCharacteristics.getAvailableCaptureRequestKeys(currentExtension)
          .contains(CaptureRequest.CONTROL_ZOOM_RATIO) &&
        extensionCharacteristics.getAvailableCaptureRequestKeys(currentExtension)
          .contains(CaptureRequest.EXTENSION_STRENGTH)
      isPostviewAvailable = extensionCharacteristics.isPostviewAvailable(currentExtension)
      isCaptureProcessProgressAvailable =
        extensionCharacteristics.isCaptureProcessProgressAvailable(currentExtension)

      requireActivity().runOnUiThread {
        isExtensionStrengthAvailableState.value = isExtensionStrengthAvailable
        isPostviewAvailableState.value = isPostviewAvailable
        isCaptureProcessProgressAvailableState.value = isCaptureProcessProgressAvailable
      }
    }
  }

  private fun initializeCamera() = lifecycleScope.launch(Dispatchers.IO) {
    cameraDevice = openCamera(cameraManager, args.cameraId)
    startPreview()
  }

  @SuppressLint("MissingPermission")
  private suspend fun openCamera(
    manager: CameraManager,
    cameraId: String,
  ): CameraDevice = suspendCancellableCoroutine { cont ->
    manager.openCamera(cameraId, Dispatchers.IO.asExecutor(), object : CameraDevice.StateCallback() {
      override fun onOpened(device: CameraDevice) = cont.resume(device)

      override fun onDisconnected(device: CameraDevice) {
        Log.w(TAG, "Camera $cameraId has been disconnected")
        requireActivity().finish()
      }

      override fun onError(device: CameraDevice, error: Int) {
        val msg = when (error) {
          ERROR_CAMERA_DEVICE -> "Fatal (device)"
          ERROR_CAMERA_DISABLED -> "Device policy"
          ERROR_CAMERA_IN_USE -> "Camera in use"
          ERROR_CAMERA_SERVICE -> "Fatal (service)"
          ERROR_MAX_CAMERAS_IN_USE -> "Maximum cameras in use"
          else -> "Unknown"
        }
        val exc = RuntimeException("Camera $cameraId error: ($error) $msg")
        Log.e(TAG, exc.message, exc)
        if (cont.isActive) cont.resumeWithException(exc)
      }
    })
  }

  @Throws(CameraAccessException::class)
  private fun pickPreviewResolution(manager: CameraManager, cameraId: String) : Size {
    val characteristics = manager.getCameraCharacteristics(cameraId)
    val map = characteristics.get(
      CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP
    )
    val textureSizes = map!!.getOutputSizes(
      SurfaceTexture::class.java
    )
    val displaySize = Point()
    val displayMetrics = requireActivity().resources.displayMetrics
    displaySize.x = displayMetrics.widthPixels
    displaySize.y = displayMetrics.heightPixels
    if (displaySize.x < displaySize.y) {
      displaySize.x = displayMetrics.heightPixels
      displaySize.y = displayMetrics.widthPixels
    }

    val targetRatio = if (cameraMode == "PHOTO") {
      val yuvColorEncodingSystemSizes = extensionCharacteristics.getExtensionSupportedSizes(
        currentExtension, ImageFormat.YUV_420_888
      )
      val jpegSizes = extensionCharacteristics.getExtensionSupportedSizes(
        currentExtension, ImageFormat.JPEG
      )
      val stillCaptureSize = if (jpegSizes.isEmpty()) {
        yuvColorEncodingSystemSizes.maxByOrNull { it.width * it.height } ?: Size(4, 3)
      } else {
        jpegSizes.maxByOrNull { it.width * it.height }!!
      }
      val finalCaptureSize = if (Build.VERSION.SDK_INT >= 35 && args.jpegR) {
        val jpegRSizes = extensionCharacteristics.getExtensionSupportedSizes(
          currentExtension, ImageFormat.JPEG_R
        )
        if (jpegRSizes.isNotEmpty()) {
          jpegRSizes.maxByOrNull { it.width * it.height }!!
        } else {
          stillCaptureSize
        }
      } else {
        stillCaptureSize
      }
      finalCaptureSize.width.toFloat() / finalCaptureSize.height.toFloat()
    } else {
      16f / 9f
    }

    val extensionSizes = extensionCharacteristics.getExtensionSupportedSizes(
      currentExtension, SurfaceTexture::class.java
    )
    if (extensionSizes.isEmpty()) {
      Toast.makeText(
        requireActivity(), "Invalid preview extension sizes!.",
        Toast.LENGTH_SHORT
      ).show()
      requireActivity().finish()
    }

    val intersectionSizes = extensionSizes.filter { textureSizes.contains(it) }
    val candidates = if (intersectionSizes.isNotEmpty()) intersectionSizes else extensionSizes

    val matchingSizes = candidates.filter { sz ->
      val arRatio = sz.width.toFloat() / sz.height
      abs(arRatio - targetRatio) < 0.05f
    }

    val finalCandidates = if (matchingSizes.isNotEmpty()) matchingSizes else candidates

    var previewSize = finalCandidates[0]
    var currentDistance = Int.MAX_VALUE
    for (sz in finalCandidates) {
      val distance = abs(sz.width * sz.height - displaySize.x * displaySize.y)
      if (currentDistance > distance) {
        currentDistance = distance
        previewSize = sz
      }
    }

    return previewSize
  }

  @Synchronized
  private fun startPreview() {
    val currentTexture = textureView
    if (currentTexture == null || !currentTexture.isAvailable) {
      return
    }

    requireActivity().runOnUiThread {
      try {
        previewSize = pickPreviewResolution(cameraManager, args.cameraId)
        previewSurface = createPreviewSurface(previewSize)

        if (cameraMode == "PHOTO") {
          stillImageReader = createStillImageReader()
          postviewImageReader = createPostviewImageReader()
          isPostviewAvailable = postviewImageReader != null

          isPostviewAvailableState.value = isPostviewAvailable
          activeSizesStringState.value = "${previewSize.width}x${previewSize.height} / ${stillImageReader.width}x${stillImageReader.height}"

          val outputConfig = ArrayList<OutputConfiguration>()
          outputConfig.add(OutputConfiguration(stillImageReader.surface))
          outputConfig.add(OutputConfiguration(previewSurface))
          val extensionConfiguration = ExtensionSessionConfiguration(
            currentExtension, outputConfig,
            Dispatchers.IO.asExecutor(), object : CameraExtensionSession.StateCallback() {
              override fun onClosed(session: CameraExtensionSession) {
                if (restartPreview) {
                  stillImageReader.close()
                  postviewImageReader?.close()
                  restartPreview = false
                  startPreview()
                } else {
                  cameraDevice.close()
                }
              }

              override fun onConfigured(session: CameraExtensionSession) {
                cameraExtensionSession = session
                submitRequest(
                  CameraDevice.TEMPLATE_PREVIEW,
                  previewSurface,
                  true
                ) { request ->
                  request.apply {
                    set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
                    if (isExposureSupported && exposureValue != 0) {
                      set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureValue)
                    }
                  }
                }
              }

              override fun onConfigureFailed(session: CameraExtensionSession) {
                Toast.makeText(
                  requireActivity(),
                  "Failed to start camera extension preview.",
                  Toast.LENGTH_SHORT
                ).show()
                requireActivity().finish()
              }
            }
          )
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            postviewImageReader?.let {
              extensionConfiguration.postviewOutputConfiguration = OutputConfiguration(it.surface)
            }
          }
          cameraDevice.createExtensionSession(extensionConfiguration)
        } else {
          // Phase 2: Video Capture Session
          isVideoSessionActive = true
          setupMediaRecorder()

          val previewOutputConfig = OutputConfiguration(previewSurface)
          val recorderOutputConfig = OutputConfiguration(mediaRecorder!!.surface)

          val enableHdr = isHdrVideoSupported && isHdrVideoEnabledState.value
          if (enableHdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            previewOutputConfig.setDynamicRangeProfile(DynamicRangeProfiles.HLG10)
            recorderOutputConfig.setDynamicRangeProfile(DynamicRangeProfiles.HLG10)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
              requireActivity().window.colorMode = android.content.pm.ActivityInfo.COLOR_MODE_HDR
            }
          } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
              requireActivity().window.colorMode = android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT
            }
          }

          val activeHdrLabel = if (enableHdr) "HDR10" else "SDR"
          activeSizesStringState.value = "${previewSize.width}x${previewSize.height} / 1920x1080 ($activeHdrLabel)"

          val outputConfigs = listOf(previewOutputConfig, recorderOutputConfig)

          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val sessionConfiguration = SessionConfiguration(
              SessionConfiguration.SESSION_REGULAR,
              outputConfigs,
              Dispatchers.IO.asExecutor(),
              object : CameraCaptureSession.StateCallback() {
                override fun onClosed(session: CameraCaptureSession) {
                  if (restartPreview) {
                    restartPreview = false
                    startPreview()
                  } else {
                    cameraDevice.close()
                  }
                }

                override fun onConfigured(session: CameraCaptureSession) {
                  cameraCaptureSession = session
                  submitVideoPreviewRequest()
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                  Toast.makeText(
                    requireActivity(),
                    "Failed to start video session.",
                    Toast.LENGTH_SHORT
                  ).show()
                  requireActivity().finish()
                }
              }
            )
            cameraDevice.createCaptureSession(sessionConfiguration)
          } else {
            @Suppress("DEPRECATION")
            cameraDevice.createCaptureSession(listOf(previewSurface, mediaRecorder!!.surface), object : CameraCaptureSession.StateCallback() {
              override fun onClosed(session: CameraCaptureSession) {
                if (restartPreview) {
                  restartPreview = false
                  startPreview()
                } else {
                  cameraDevice.close()
                }
              }

              override fun onConfigured(session: CameraCaptureSession) {
                cameraCaptureSession = session
                submitVideoPreviewRequest()
              }

              override fun onConfigureFailed(session: CameraCaptureSession) {
                Toast.makeText(
                  requireActivity(),
                  "Failed to start standard video session.",
                  Toast.LENGTH_SHORT
                ).show()
                requireActivity().finish()
              }
            }, Handler(Looper.getMainLooper()))
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "Failed during preview initialization", e)
        Toast.makeText(
          requireActivity(), "Failed during preview: ${e.message}",
          Toast.LENGTH_SHORT
        ).show()
        requireActivity().finish()
      }
    }
  }

  private fun createPreviewSurface(previewSize: Size): Surface {
    val texture = textureView!!.surfaceTexture
    texture?.setDefaultBufferSize(previewSize.width, previewSize.height)
    return Surface(texture)
  }

  private fun createStillImageReader(): ImageReader {
    var stillFormat: Int
    var stillCaptureSize: Size

    val yuvColorEncodingSystemSizes = extensionCharacteristics.getExtensionSupportedSizes(
      currentExtension, ImageFormat.YUV_420_888
    )
    val jpegSizes = extensionCharacteristics.getExtensionSupportedSizes(
      currentExtension, ImageFormat.JPEG
    )
    stillFormat = if (jpegSizes.isEmpty()) ImageFormat.YUV_420_888 else ImageFormat.JPEG
    stillCaptureSize = if (jpegSizes.isEmpty()) {
      yuvColorEncodingSystemSizes.maxByOrNull { it.width * it.height } ?: Size(1920, 1080)
    } else {
      jpegSizes.maxByOrNull { it.width * it.height }!!
    }

    if (Build.VERSION.SDK_INT >= 35) {
      val jpegRSizes = extensionCharacteristics.getExtensionSupportedSizes(
        currentExtension, ImageFormat.JPEG_R
      )
      if (args.jpegR && jpegRSizes.isNotEmpty()) {
        stillFormat = ImageFormat.JPEG_R
        stillCaptureSize = jpegRSizes.maxByOrNull { it.width * it.height }!!
      }
    }
    val stillImageReader = ImageReader.newInstance(
      stillCaptureSize.width,
      stillCaptureSize.height, stillFormat, 1
    )
    stillImageReader.setOnImageAvailableListener(
      { reader: ImageReader ->
        try {
          reader.acquireLatestImage().use { image ->
            hideCaptureProgressUI()
            
            // Save to public photo Gallery (MediaStore) via MediaSaver!
            val isFront = lensFacing == CameraCharacteristics.LENS_FACING_FRONT
            val uri = MediaSaver.saveImage(requireContext(), image, args.jpegR, isFront)
            
            requireActivity().runOnUiThread {
              if (uri != null) {
                lastThumbnailUriState.value = uri
                Toast.makeText(
                  requireActivity(), "Photo saved to Gallery!",
                  Toast.LENGTH_SHORT
                ).show()
              } else {
                Toast.makeText(
                  requireActivity(), "Failed to save photo.",
                  Toast.LENGTH_SHORT
                ).show()
              }
            }
          }
        } catch (e: Exception) {
          e.printStackTrace()
        }
      }, storeHandler
    )
    return stillImageReader
  }

  private fun createPostviewImageReader(): ImageReader? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || !isPostviewAvailable) {
      return null
    }

    val jpegSupportedSizes = extensionCharacteristics.getPostviewSupportedSizes(
      currentExtension,
      Size(stillImageReader.width, stillImageReader.height),
      ImageFormat.JPEG
    )
    val yuvSupportedSizes = extensionCharacteristics.getPostviewSupportedSizes(
      currentExtension,
      Size(stillImageReader.width, stillImageReader.height),
      ImageFormat.YUV_420_888
    )
    val postviewSize: Size
    val postviewFormat: Int
    if (jpegSupportedSizes.isNotEmpty()) {
      postviewSize = jpegSupportedSizes[0]
      postviewFormat = ImageFormat.JPEG
    } else if (yuvSupportedSizes.isNotEmpty()){
      postviewSize = yuvSupportedSizes[0]
      postviewFormat = ImageFormat.YUV_420_888
    } else {
      return null
    }
    val postviewImageReader =
      ImageReader.newInstance(postviewSize.width, postviewSize.height, postviewFormat, 1)
    postviewImageReader.setOnImageAvailableListener(
      { reader: ImageReader ->
        try {
          reader.acquireLatestImage().use { image ->
            // Postview rendering can be integrated here
          }
        } catch (e: Exception) {
          e.printStackTrace()
        }
      }, storeHandler
    )

    return postviewImageReader
  }

  private fun calculateRemainingDurationInMs(): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      return 0
    }
    if (stillCaptureLatency == null) {
      return 0
    }

    val currentTimestampMs = SystemClock.elapsedRealtime()
    val pastTimeMs = currentTimestampMs - progressStartTimestampMs
    val remainingTimeMs = if (progressState == PROGRESS_STATE_HOLD_STILL) {
      stillCaptureLatency!!.captureLatency - pastTimeMs
    } else {
      stillCaptureLatency!!.processingLatency - pastTimeMs
    }

    return if (remainingTimeMs > 0) remainingTimeMs else 0
  }

  private fun calculateProgressByRemainingDuration(): Int {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      return 0
    }
    if (stillCaptureLatency == null) {
      return 0
    }

    val currentTimestampMs = SystemClock.elapsedRealtime()
    val pastTimeMs = currentTimestampMs - progressStartTimestampMs
    return (if (progressState == PROGRESS_STATE_HOLD_STILL) {
      pastTimeMs * 100 / stillCaptureLatency!!.captureLatency
    } else {
      pastTimeMs * 100 / stillCaptureLatency!!.processingLatency
    }).toInt()
  }

  private fun takePicture() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      cameraExtensionSession.realtimeStillCaptureLatency?.let {
        stillCaptureLatency = it
        progressStartTimestampMs = SystemClock.elapsedRealtime()
      }
      captureProcessingProgress = -1
      showCaptureProgressUI()
    }

    // Calculate JPEG orientation based on device physical rotation and SENSOR_ORIENTATION
    val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
    val jpegOrientation = if (lensFacing == CameraCharacteristics.LENS_FACING_FRONT) {
      (sensorOrientation - deviceOrientation + 360) % 360
    } else {
      (sensorOrientation + deviceOrientation) % 360
    }

    submitRequest(
      CameraDevice.TEMPLATE_STILL_CAPTURE,
      if (isPostviewAvailable) {
        listOf(stillImageReader.surface, postviewImageReader!!.surface)
      } else {
        listOf(stillImageReader.surface)
      },
      false
    ) { request ->
      request.apply {
        set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
        if (isExposureSupported && exposureValue != 0) {
          set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureValue)
        }
        set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
        set(CaptureRequest.JPEG_QUALITY, 100.toByte())
        setTag(STILL_CAPTURE_TAG)
      }
    }
  }

  private fun showCaptureProgressUI() {
    if (stillCaptureLatency == null && !isCaptureProcessProgressAvailable && !isPostviewAvailable) {
      return
    }

    progressState = PROGRESS_STATE_HOLD_STILL
    requireActivity().runOnUiThread {
      captureStateNameState.value = getString(R.string.state_hold_still)
      progressPercentState.value = if (stillCaptureLatency == null) -1 else 0
    }

    if (stillCaptureLatency != null) {
      progressInfoScheduledFuture = Executors.newSingleThreadScheduledExecutor()
        .scheduleAtFixedRate(
          { updateProgressInfo() }, 0, 100, TimeUnit.MILLISECONDS
        )
    }
  }

  private fun updateProgressInfo() {
    requireActivity().runOnUiThread {
      captureStateNameState.value = when (progressState) {
        PROGRESS_STATE_HOLD_STILL -> resources.getString(R.string.state_hold_still)
        PROGRESS_STATE_STILL_PROCESSING -> resources.getString(R.string.state_still_processing)
        else -> ""
      }

      if (progressState == PROGRESS_STATE_STILL_PROCESSING && isCaptureProcessProgressAvailable) {
        progressPercentState.value = captureProcessingProgress
        if (captureProcessingProgress == 100) {
          hideCaptureProgressUI()
        }
      }

      stillCaptureLatency?.let {
        val remainingDurationMs = calculateRemainingDurationInMs()
        remainingLatencyMsState.value = remainingDurationMs
        
        if (progressState == PROGRESS_STATE_HOLD_STILL || !isCaptureProcessProgressAvailable) {
          progressPercentState.value = calculateProgressByRemainingDuration()
        }
        
        if (remainingDurationMs.toInt() == 0 && progressState == PROGRESS_STATE_HOLD_STILL) {
          progressState = PROGRESS_STATE_STILL_PROCESSING
          progressStartTimestampMs = SystemClock.elapsedRealtime()
          updateProgressInfo()
        }
      }
    }
  }

  private fun hideCaptureProgressUI() {
    progressState = PROGRESS_STATE_DONE
    requireActivity().runOnUiThread {
      captureStateNameState.value = ""
      progressPercentState.value = -1
      remainingLatencyMsState.value = 0L
    }
    progressInfoScheduledFuture?.apply {
      cancel(true)
      progressInfoScheduledFuture = null
    }
  }

  private fun submitRequest(
    templateType: Int,
    target: Surface,
    isRepeating: Boolean,
    block: (captureRequest: CaptureRequest.Builder) -> CaptureRequest.Builder) {
    submitRequest(templateType, listOf(target), isRepeating, block)
  }

  private fun submitRequest(
    templateType: Int,
    targets: List<Surface>,
    isRepeating: Boolean,
    block: (captureRequest: CaptureRequest.Builder) -> CaptureRequest.Builder) {
    if (!::cameraExtensionSession.isInitialized) {
      Log.w(TAG, "submitRequest called but cameraExtensionSession is not initialized!")
      return
    }
    try {
      val captureBuilder = cameraDevice.createCaptureRequest(templateType)
        .apply {
          targets.forEach {
            addTarget(it)
          }
          if (tag != null) {
            setTag(tag)
          }
          block(this)
        }
      if (isRepeating) {
        cameraExtensionSession.setRepeatingRequest(
          captureBuilder.build(),
          Dispatchers.IO.asExecutor(),
          captureCallbacks
        )
      } else {
        cameraExtensionSession.capture(
          captureBuilder.build(),
          Dispatchers.IO.asExecutor(),
          captureCallbacks
        )
      }
    } catch (e: CameraAccessException) {
      Toast.makeText(
        requireActivity(), "Camera failed to submit capture request!.",
        Toast.LENGTH_SHORT
      ).show()
    }
  }

  override fun onStop() {
    super.onStop()
    orientationEventListener?.disable()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      try {
        requireActivity().window.colorMode = android.content.pm.ActivityInfo.COLOR_MODE_DEFAULT
      } catch (e: Exception) {
        // ignore if activity is already detached
      }
    }
    try {
      clearPendingAutoFocusReset()
      if (isRecording) {
        stopVideoRecording()
      }
      cameraDevice.close()
    } catch (exc: Throwable) {
      Log.e(TAG, "Error closing camera", exc)
    }
  }

  override fun onDestroy() {
    super.onDestroy()
    storeThread.quitSafely()
  }

  override fun onResume() {
    super.onResume()
    orientationEventListener?.enable()
    if (textureView != null && textureView!!.isAvailable) {
      initializeCamera()
    }
  }

  private fun clearPendingAutoFocusReset() {
    tapToFocusTimeoutHandler.removeCallbacksAndMessages(null)
  }

  private fun queueAutoFocusReset() {
    tapToFocusTimeoutHandler.postDelayed({
      Log.v(TAG, "Reset auto focus back to continuous picture/video")
      if (cameraMode == "PHOTO") {
        if (::cameraExtensionSession.isInitialized) {
          try {
            cameraExtensionSession.stopRepeating()
            submitRequest(
              CameraDevice.TEMPLATE_PREVIEW,
              previewSurface,
              true,
            ) { builder ->
              builder.apply {
                set(
                  CaptureRequest.CONTROL_AF_MODE,
                  CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
              }
            }
          } catch (e: Exception) {
            Log.e(TAG, "Failed to reset photo autofocus", e)
          }
        }
      } else {
        cameraCaptureSession?.let { session ->
          try {
            // Cancel current AF trigger and switch back to CONTINUOUS_VIDEO
            val builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
            builder.addTarget(previewSurface)
            if (isRecording) {
              mediaRecorder?.surface?.let { builder.addTarget(it) }
            }
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
            if (isExposureSupported && exposureValue != 0) {
              builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureValue)
            }
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            configureVideoStabilization(builder)
            session.capture(builder.build(), object : CameraCaptureSession.CaptureCallback() {
              override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult
              ) {
                try {
                  val repeatBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                  repeatBuilder.addTarget(previewSurface)
                  if (isRecording) {
                    mediaRecorder?.surface?.let { repeatBuilder.addTarget(it) }
                  }
                  repeatBuilder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
                  if (isExposureSupported && exposureValue != 0) {
                    repeatBuilder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureValue)
                  }
                  repeatBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                  configureVideoStabilization(repeatBuilder)
                  session.setRepeatingRequest(repeatBuilder.build(), null, null)
                } catch (e: Exception) {
                  Log.e(TAG, "Failed to reset video autofocus repeating request", e)
                }
              }
            }, null)
          } catch (e: Exception) {
            Log.e(TAG, "Failed to reset video autofocus", e)
          }
        }
      }
    }, AUTO_FOCUS_TIMEOUT_MILLIS)
  }

  private fun tapToFocus(event: MotionEvent): Boolean {
    if (!hasAutoFocusMeteringSupport()) {
      return false
    }

    if (cameraMode == "PHOTO") {
      if (::cameraExtensionSession.isInitialized) {
        try {
          cameraExtensionSession.stopRepeating()
        } catch (e: Exception) {
          Log.e(TAG, "Failed to stop repeating in tapToFocus PHOTO", e)
        }
      }
    } else {
      try {
        cameraCaptureSession?.stopRepeating()
      } catch (e: Exception) {
        Log.e(TAG, "Failed to stop repeating in tapToFocus VIDEO", e)
      }
    }

    cancelPendingAutoFocus()

    // Capture visual focus ring coordinates
    focusPointState.value = androidx.compose.ui.geometry.Offset(event.x, event.y)
    tapToFocusTimeoutHandler.removeCallbacksAndMessages(null)
    tapToFocusTimeoutHandler.postDelayed({
      focusPointState.value = null
    }, 1500)

    startAutoFocus(meteringRectangle(event))

    return true
  }

  private fun hasAutoFocusMeteringSupport(): Boolean {
    if (characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) == 0) {
      return false
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val availableExtensionRequestKeys =
        extensionCharacteristics.getAvailableCaptureRequestKeys(currentExtension)
      return availableExtensionRequestKeys.contains(CaptureRequest.CONTROL_AF_TRIGGER) &&
              availableExtensionRequestKeys.contains(CaptureRequest.CONTROL_AF_MODE) &&
              availableExtensionRequestKeys.contains(CaptureRequest.CONTROL_AF_REGIONS)
    }

    return false
  }

  private fun hasZoomSupport(): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val availableExtensionRequestKeys =
        extensionCharacteristics.getAvailableCaptureRequestKeys(currentExtension)
      return availableExtensionRequestKeys.contains(CaptureRequest.CONTROL_ZOOM_RATIO)
    }

    return false
  }

  private fun meteringRectangle(event: MotionEvent): MeteringRectangle {
    val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION)!!
    val sensorSize = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)!!

    val halfMeteringRectWidth = (METERING_RECTANGLE_SIZE * sensorSize.width()) / 2
    val halfMeteringRectHeight = (METERING_RECTANGLE_SIZE * sensorSize.height()) / 2

    val viewWidth = textureView?.width?.toFloat() ?: previewSize.height.toFloat()
    val viewHeight = textureView?.height?.toFloat() ?: previewSize.width.toFloat()

    val normalizedPoint = floatArrayOf(event.x / viewWidth, event.y / viewHeight)

    Matrix().apply {
      postRotate(-sensorOrientation.toFloat(), 0.5f, 0.5f)
      postScale(sensorSize.width().toFloat(), sensorSize.height().toFloat())
      mapPoints(normalizedPoint)
    }

    val meteringRegion = Rect(
      (normalizedPoint[0] - halfMeteringRectWidth).toInt().coerceIn(0, sensorSize.width()),
      (normalizedPoint[1] - halfMeteringRectHeight).toInt().coerceIn(0, sensorSize.height()),
      (normalizedPoint[0] + halfMeteringRectWidth).toInt().coerceIn(0, sensorSize.width()),
      (normalizedPoint[1] + halfMeteringRectHeight).toInt().coerceIn(0, sensorSize.height())
    )

    return MeteringRectangle(meteringRegion, MeteringRectangle.METERING_WEIGHT_MAX)
  }

  private fun startAutoFocus(meteringRectangle: MeteringRectangle) {
    if (cameraMode == "PHOTO") {
      submitRequest(
        CameraDevice.TEMPLATE_PREVIEW,
        previewSurface,
        false,
      ) { request ->
        request.apply {
          set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meteringRectangle))
          set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
          set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
          setTag(AUTO_FOCUS_TAG)
        }
      }
    } else {
      cameraCaptureSession?.let { session ->
        try {
          val builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
          builder.addTarget(previewSurface)
          if (isRecording) {
            mediaRecorder?.surface?.let { builder.addTarget(it) }
          }
          builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
          if (isExposureSupported && exposureValue != 0) {
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureValue)
          }
          builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meteringRectangle))
          builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
          builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
          configureVideoStabilization(builder)
          
          session.capture(builder.build(), object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
              session: CameraCaptureSession,
              request: CaptureRequest,
              result: TotalCaptureResult
            ) {
              Log.v(TAG, "Video Autofocus trigger completed")
              try {
                val repeatBuilder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                repeatBuilder.addTarget(previewSurface)
                if (isRecording) {
                  mediaRecorder?.surface?.let { repeatBuilder.addTarget(it) }
                }
                repeatBuilder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
                if (isExposureSupported && exposureValue != 0) {
                  repeatBuilder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureValue)
                }
                repeatBuilder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meteringRectangle))
                repeatBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                configureVideoStabilization(repeatBuilder)
                session.setRepeatingRequest(repeatBuilder.build(), null, null)
              } catch (e: Exception) {
                Log.e(TAG, "Failed to set repeating video focus request", e)
              }
              queueAutoFocusReset()
            }
          }, null)
        } catch (e: Exception) {
          Log.e(TAG, "Failed to start video autofocus", e)
        }
      }
    }
  }

  private fun cancelPendingAutoFocus() {
    clearPendingAutoFocusReset()
    if (cameraMode == "PHOTO") {
      if (::cameraExtensionSession.isInitialized) {
        try {
          submitRequest(
            CameraDevice.TEMPLATE_PREVIEW,
            previewSurface,
            true
          ) { request ->
            request.apply {
              set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
              set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
              set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
            }
          }
        } catch (e: Exception) {
          Log.e(TAG, "Failed to cancel pending photo autofocus", e)
        }
      }
    } else {
      cameraCaptureSession?.let { session ->
        try {
          val builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
          builder.addTarget(previewSurface)
          if (isRecording) {
            mediaRecorder?.surface?.let { builder.addTarget(it) }
          }
          builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
          if (isExposureSupported && exposureValue != 0) {
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, exposureValue)
          }
          builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL)
          builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
          configureVideoStabilization(builder)
          session.setRepeatingRequest(builder.build(), null, null)
        } catch (e: Exception) {
          Log.e(TAG, "Failed to cancel pending video autofocus", e)
        }
      }
    }
  }

  private fun startZoom(scaleFactor: Float) {
    zoomRatio =
      (zoomRatio * scaleFactor).coerceIn(ZoomUtil.minZoom(), ZoomUtil.maxZoom(characteristics))
    zoomRatioState.value = zoomRatio
    Log.d(TAG, "onScale: $zoomRatio")
    showZoomBadgeTemporarily()
    applyZoomRequest()
  }

  private fun setZoomAbsolute(ratio: Float) {
    zoomRatio = ratio.coerceIn(ZoomUtil.minZoom(), ZoomUtil.maxZoom(characteristics))
    zoomRatioState.value = zoomRatio
    Log.d(TAG, "setZoomAbsolute: $zoomRatio")
    showZoomBadgeTemporarily()
    applyZoomRequest()
  }

  private fun showZoomBadgeTemporarily() {
    isZoomBadgeVisibleState.value = true
    zoomBadgeTimeoutHandler.removeCallbacksAndMessages(null)
    zoomBadgeTimeoutHandler.postDelayed({
      isZoomBadgeVisibleState.value = false
    }, 1200)
  }

  private fun applyZoomRequest() {
    if (cameraMode == "PHOTO") {
      submitRequest(
        CameraDevice.TEMPLATE_PREVIEW,
        previewSurface,
        true
      ) { request ->
        request.apply {
          set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
        }
      }
    } else {
      submitVideoPreviewRequest()
    }
  }

  private fun toggleHdrVideo() {
    if (isRecording) return
    isHdrVideoEnabledState.value = !isHdrVideoEnabledState.value
    if (cameraMode == "VIDEO") {
      requireActivity().runOnUiThread {
        restartPreview = true
        startPreview()
      }
    }
  }

  companion object {
    private val TAG = CameraFragment::class.java.simpleName
    private const val STILL_CAPTURE_TAG = "still_capture_tag"
    private const val AUTO_FOCUS_TAG = "auto_focus_tag"
    private const val AUTO_FOCUS_TIMEOUT_MILLIS = 5_000L
    private const val METERING_RECTANGLE_SIZE = 0.15f

    private fun getExtensionLabel(extension: Int): String {
      return when (extension) {
        CameraExtensionCharacteristics.EXTENSION_HDR -> "HDR"
        CameraExtensionCharacteristics.EXTENSION_NIGHT -> "NIGHT"
        CameraExtensionCharacteristics.EXTENSION_BOKEH -> "BOKEH"
        CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH-> "FACE RETOUCH"
        else -> "AUTO"
      }
    }
  }
}

@Composable
private fun FocusRingOverlay(focusPoint: Offset?) {
  if (focusPoint == null) return

  val scale = remember { Animatable(2.0f) }
  val alpha = remember { Animatable(1.0f) }

  LaunchedEffect(focusPoint) {
    scale.snapTo(2.0f)
    alpha.snapTo(1.0f)
    scale.animateTo(
      targetValue = 1.0f,
      animationSpec = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessLow
      )
    )
    kotlinx.coroutines.delay(800)
    alpha.animateTo(
      targetValue = 0.0f,
      animationSpec = tween(durationMillis = 400, easing = LinearEasing)
    )
  }

  Canvas(
    modifier = Modifier.fillMaxSize()
  ) {
    val radius = 40.dp.toPx() * scale.value
    val strokeWidth = 2.dp.toPx()
    val ringColor = Color(0xFFFFCC00).copy(alpha = alpha.value) // Premium neon amber

    drawCircle(
      color = ringColor,
      radius = radius,
      center = focusPoint,
      style = Stroke(width = strokeWidth)
    )

    val tickLength = 10.dp.toPx()
    val tickOffset = radius + 2.dp.toPx()

    // Top-left
    drawLine(ringColor, Offset(focusPoint.x - tickOffset, focusPoint.y - tickOffset), Offset(focusPoint.x - tickOffset + tickLength, focusPoint.y - tickOffset), strokeWidth)
    drawLine(ringColor, Offset(focusPoint.x - tickOffset, focusPoint.y - tickOffset), Offset(focusPoint.x - tickOffset, focusPoint.y - tickOffset + tickLength), strokeWidth)

    // Top-right
    drawLine(ringColor, Offset(focusPoint.x + tickOffset, focusPoint.y - tickOffset), Offset(focusPoint.x + tickOffset - tickLength, focusPoint.y - tickOffset), strokeWidth)
    drawLine(ringColor, Offset(focusPoint.x + tickOffset, focusPoint.y - tickOffset), Offset(focusPoint.x + tickOffset, focusPoint.y - tickOffset + tickLength), strokeWidth)

    // Bottom-left
    drawLine(ringColor, Offset(focusPoint.x - tickOffset, focusPoint.y + tickOffset), Offset(focusPoint.x - tickOffset + tickLength, focusPoint.y + tickOffset), strokeWidth)
    drawLine(ringColor, Offset(focusPoint.x - tickOffset, focusPoint.y + tickOffset), Offset(focusPoint.x - tickOffset, focusPoint.y + tickOffset - tickLength), strokeWidth)

    // Bottom-right
    drawLine(ringColor, Offset(focusPoint.x + tickOffset, focusPoint.y + tickOffset), Offset(focusPoint.x + tickOffset - tickLength, focusPoint.y + tickOffset), strokeWidth)
    drawLine(ringColor, Offset(focusPoint.x + tickOffset, focusPoint.y + tickOffset), Offset(focusPoint.x + tickOffset, focusPoint.y + tickOffset - tickLength), strokeWidth)
  }
}
