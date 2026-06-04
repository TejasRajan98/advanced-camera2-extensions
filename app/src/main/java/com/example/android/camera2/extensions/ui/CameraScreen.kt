package com.example.android.camera2.extensions.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun CameraScreen(
    cameraId: String,
    jpegR: Boolean,
    currentExtensionName: String,
    onExtensionChange: () -> Unit,
    zoomRatio: Float,
    maxZoom: Float,
    onZoomChange: (Float) -> Unit,
    extensionStrength: Int,
    isExtensionStrengthAvailable: Boolean,
    onStrengthChange: (Int) -> Unit,
    isPostviewAvailable: Boolean,
    isCaptureProcessProgressAvailable: Boolean,
    captureStateName: String,
    progressPercent: Int,
    estimatedLatencyMs: Long,
    remainingLatencyMs: Long,
    lastThumbnailUri: Uri?,
    activeSizesString: String,
    cameraCharacteristics: CameraCharacteristics?,
    onThumbnailClick: () -> Unit,
    onCaptureClick: () -> Unit,
    onBackClick: () -> Unit,
    
    // Phase 2 Additions
    cameraMode: String, // "PHOTO" or "VIDEO"
    onModeChange: (String) -> Unit,
    isRecording: Boolean,
    recordingTime: String,
    exposureValue: Int,
    exposureRangeMin: Int,
    exposureRangeMax: Int,
    isExposureSupported: Boolean,
    onExposureChange: (Int) -> Unit,
    
    isOisSupported: Boolean,
    activeStabilizationMode: String,
    isStabilizationEnabled: Boolean,
    onStabilizationToggle: () -> Unit,
    
    // Phase 7 Dynamic Dynamic Range (HDR Video)
    isHdrVideoSupported: Boolean,
    isHdrVideoEnabled: Boolean,
    onHdrVideoToggle: () -> Unit,
    
    viewfinderContent: @Composable () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberBottomSheetState(initialValue = BottomSheetValue.Collapsed)
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)
    val scope = rememberCoroutineScope()

    // Load recent image/video bitmap as thumbnail
    val thumbnailBitmap = remember(lastThumbnailUri) {
        lastThumbnailUri?.let { uri ->
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.loadThumbnail(uri, Size(128, 128), null)
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                }
            } catch (e: Exception) {
                null
            }
        }
    }

    MaterialTheme(
        colors = darkColors(
            primary = Color(0xFF6366F1),
            background = Color(0xFF020617),
            surface = Color(0xFF0F172A)
        )
    ) {
        BottomSheetScaffold(
            scaffoldState = scaffoldState,
            sheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            sheetBackgroundColor = Color(0xFF0F172A).copy(alpha = 0.95f),
            sheetPeekHeight = 0.dp,
            sheetContent = {
                DebugDashboardSheet(
                    cameraId = cameraId,
                    jpegR = jpegR,
                    currentExtensionName = currentExtensionName,
                    zoomRatio = zoomRatio,
                    maxZoom = maxZoom,
                    extensionStrength = extensionStrength,
                    isExtensionStrengthAvailable = isExtensionStrengthAvailable,
                    isPostviewAvailable = isPostviewAvailable,
                    isCaptureProcessProgressAvailable = isCaptureProcessProgressAvailable,
                    estimatedLatencyMs = estimatedLatencyMs,
                    activeSizesString = activeSizesString,
                    cameraCharacteristics = cameraCharacteristics,
                    cameraMode = cameraMode,
                    isRecording = isRecording,
                    exposureValue = exposureValue,
                    exposureRangeMin = exposureRangeMin,
                    exposureRangeMax = exposureRangeMax,
                    isExposureSupported = isExposureSupported,
                    isOisSupported = isOisSupported,
                    activeStabilizationMode = activeStabilizationMode,
                    isStabilizationEnabled = isStabilizationEnabled,
                    onStabilizationToggle = onStabilizationToggle,
                    isHdrVideoSupported = isHdrVideoSupported,
                    isHdrVideoEnabled = isHdrVideoEnabled,
                    onHdrVideoToggle = onHdrVideoToggle
                )
            }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                // Low latency Viewfinder
                Box(modifier = Modifier.fillMaxSize()) {
                    viewfinderContent()
                }

                // Top Controls Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }

                    // Mode indicator badge (cycles extensions in Photo mode)
                    if (cameraMode == "PHOTO") {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.Black.copy(alpha = 0.6f))
                                .clickable { onExtensionChange() }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "EXTENSION: ",
                                    color = Color.Gray,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = currentExtensionName,
                                    color = Color(0xFF818CF8),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }

                    // Stabilization & HDR status badges (Video mode)
                    if (cameraMode == "VIDEO") {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Stabilization status badge
                            val badgeBgColor = if (isStabilizationEnabled) Color(0xFF10B981).copy(alpha = 0.15f) else Color(0xFFEF4444).copy(alpha = 0.15f)
                            val badgeTextColor = if (isStabilizationEnabled) Color(0xFF10B981) else Color(0xFFEF4444)
                            val badgeText = if (isStabilizationEnabled) "STABILIZED" else "STEADY: OFF"
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(badgeBgColor)
                                    .clickable(enabled = !isRecording) { onStabilizationToggle() }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "🍃 ",
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = badgeText,
                                        color = badgeTextColor,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                            }

                            // HDR status badge
                            if (isHdrVideoSupported) {
                                val hdrBgColor = if (isHdrVideoEnabled) Color(0xFFEC4899).copy(alpha = 0.15f) else Color(0xFF6B7280).copy(alpha = 0.15f)
                                val hdrTextColor = if (isHdrVideoEnabled) Color(0xFFEC4899) else Color(0xFF9CA3AF)
                                val hdrText = if (isHdrVideoEnabled) "HDR10" else "SDR"
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(hdrBgColor)
                                        .clickable(enabled = !isRecording) { onHdrVideoToggle() }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "✨ ",
                                            fontSize = 11.sp
                                        )
                                        Text(
                                            text = hdrText,
                                            color = hdrTextColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Telemetry dashboard toggle button
                    IconButton(
                        onClick = {
                            scope.launch {
                                if (sheetState.isCollapsed) sheetState.expand() else sheetState.collapse()
                            }
                        },
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Diagnostics",
                            tint = if (sheetState.isExpanded) Color(0xFF818CF8) else Color.White
                        )
                    }
                }

                // Phase 2: Vertical Exposure Slider (Right Side of Viewfinder)
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(vertical = 12.dp, horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Clickable Sun Icon to reset exposure to 0
                        IconButton(
                            onClick = { onExposureChange(0) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Text(
                                text = "☀️",
                                fontSize = 16.sp
                            )
                        }
                        
                        if (isExposureSupported && exposureRangeMax > exposureRangeMin) {
                            val sliderValue = exposureValue.toFloat()
                            val exposureStep = remember(cameraCharacteristics) {
                                cameraCharacteristics?.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.3333f
                            }
                            val displayEv = exposureValue * exposureStep
                            
                            CustomVerticalSlider(
                                value = sliderValue,
                                onValueChange = { onExposureChange(it.roundToInt()) },
                                valueRange = exposureRangeMin.toFloat()..exposureRangeMax.toFloat(),
                                modifier = Modifier
                                    .height(200.dp)
                                    .width(80.dp)
                            )
                            
                            // Clickable EV Value pill badge to reset to 0
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (exposureValue != 0) Color(0xFF6366F1).copy(alpha = 0.15f) else Color.Transparent)
                                    .clickable { onExposureChange(0) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "%+.2f EV".format(displayEv).replace("+-", "-").replace("+0.00 EV", "0.00 EV"),
                                        color = if (exposureValue != 0) Color(0xFF818CF8) else Color.White.copy(alpha = 0.7f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (exposureValue != 0) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "TAP TO RESET",
                                            color = Color(0xFF818CF8).copy(alpha = 0.7f),
                                            fontSize = 7.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                }
                            }
                        } else {
                            // Locked or Unsupported Indicator
                            Box(
                                modifier = Modifier
                                    .height(180.dp)
                                    .width(36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "OEM\nLOCKED",
                                    color = Color.Red.copy(alpha = 0.8f),
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Black,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.rotate(270f)
                                )
                            }
                            Text(
                                text = "N/A",
                                color = Color.Gray,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                }

                // Shutter controls, progress indicator & bottom overlay
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))
                            )
                        )
                        .padding(bottom = 32.dp, start = 24.dp, end = 24.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        
                        // Video Live Timer Overlay
                        if (cameraMode == "VIDEO" && isRecording) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.Red.copy(alpha = 0.85f))
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .padding(bottom = 2.dp)
                            ) {
                                val infiniteTransition = rememberInfiniteTransition()
                                val alpha by infiniteTransition.animateFloat(
                                    initialValue = 0.2f,
                                    targetValue = 1f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(1000, easing = LinearEasing),
                                        repeatMode = RepeatMode.Reverse
                                    )
                                )
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(Color.White.copy(alpha = alpha), CircleShape)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = recordingTime,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 1.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }

                        // Capture overlay notifications (e.g. HOLD STILL)
                        if (cameraMode == "PHOTO" && captureStateName.isNotEmpty()) {
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                backgroundColor = Color(0xFFEF4444).copy(alpha = 0.9f),
                                contentColor = Color.White,
                                modifier = Modifier.padding(bottom = 24.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = captureStateName,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 14.sp,
                                        letterSpacing = 1.sp
                                    )
                                    if (remainingLatencyMs > 0) {
                                        Text(
                                            text = "Remaining: ${(remainingLatencyMs + 500) / 1000}s",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White.copy(alpha = 0.8f),
                                            modifier = Modifier.padding(top = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Strength slider overlay if applicable
                        if (cameraMode == "PHOTO" && isExtensionStrengthAvailable && extensionStrength != -1) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(0.85f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.Black.copy(alpha = 0.6f))
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "Extension Strength: $extensionStrength%",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(bottom = 2.dp)
                                )
                                Slider(
                                    value = extensionStrength.toFloat(),
                                    onValueChange = { onStrengthChange(it.toInt()) },
                                    valueRange = 0f..100f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color(0xFF6366F1),
                                        activeTrackColor = Color(0xFF818CF8),
                                        inactiveTrackColor = Color.DarkGray
                                    )
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }

                        // Zoom controller buttons overlay
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(24.dp))
                                .background(Color.Black.copy(alpha = 0.5f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(1.0f, 2.0f, 5.0f).forEach { zoomVal ->
                                if (zoomVal <= maxZoom) {
                                    val isSelected = kotlin.math.abs(zoomRatio - zoomVal) < 0.1f
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (isSelected) Color(0xFF6366F1) else Color.Transparent)
                                            .clickable { onZoomChange(zoomVal) }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = "${zoomVal.toInt()}x",
                                            color = Color.White,
                                            fontWeight = if (isSelected) FontWeight.Black else FontWeight.Normal,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        // Phase 2: Mode Selector Tab Bar (PHOTO / VIDEO Selector)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.Black.copy(alpha = 0.6f))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf("PHOTO", "VIDEO").forEach { mode ->
                                val isActive = cameraMode == mode
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (isActive) Color(0xFF6366F1) else Color.Transparent)
                                        .clickable(enabled = !isRecording) { onModeChange(mode) }
                                        .padding(horizontal = 20.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = mode,
                                        color = if (isActive) Color.White else Color.Gray,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        // Trigger actions layout
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Left: Thumbnail preview
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(Color.DarkGray.copy(alpha = 0.5f))
                                    .clickable(enabled = thumbnailBitmap != null && !isRecording) { onThumbnailClick() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (thumbnailBitmap != null) {
                                    Image(
                                        bitmap = thumbnailBitmap.asImageBitmap(),
                                        contentDescription = "Last Capture Thumbnail",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    
                                    // Overlay play triangle icon if it is a video
                                    if (lastThumbnailUri?.toString()?.contains("video") == true || 
                                        lastThumbnailUri?.toString()?.contains("Movies") == true) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = 0.3f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("▶", color = Color.White, fontSize = 16.sp)
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .background(Color.Gray.copy(alpha = 0.3f), CircleShape)
                                    )
                                }
                            }

                            // Center: Shutter with animated progress ring or Video Record Button
                            if (cameraMode == "PHOTO") {
                                ShutterProgressRing(
                                    captureStateName = captureStateName,
                                    progressPercent = progressPercent,
                                    onClick = onCaptureClick,
                                    isEnabled = captureStateName.isEmpty()
                                )
                            } else {
                                VideoRecordShutter(
                                    isRecording = isRecording,
                                    onClick = onCaptureClick
                                )
                            }

                            // Right: Ultra HDR active status indicator (disabled in Video mode)
                            Box(
                                modifier = Modifier.size(64.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (cameraMode == "PHOTO" && jpegR) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFFF43F5E).copy(alpha = 0.2f))
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "HDR",
                                            color = Color(0xFFF43F5E),
                                            fontWeight = FontWeight.Black,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ShutterProgressRing(
    captureStateName: String,
    progressPercent: Int,
    onClick: () -> Unit,
    isEnabled: Boolean
) {
    val infiniteTransition = rememberInfiniteTransition()
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        )
    )

    Box(
        modifier = Modifier.size(88.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier
            .fillMaxSize()
            .then(
                if (captureStateName.isNotEmpty() && progressPercent == -1) {
                    Modifier.rotate(rotation)
                } else Modifier
            )
        ) {
            // Draw background stroke
            drawCircle(
                color = Color.White.copy(alpha = 0.15f),
                radius = size.minDimension / 2 - 4.dp.toPx(),
                style = Stroke(width = 4.dp.toPx())
            )

            // Draw active progress arc
            if (captureStateName.isNotEmpty()) {
                val sweepAngle = if (progressPercent >= 0) {
                    (progressPercent.toFloat() / 100f) * 360f
                } else {
                    90f // Indeterminate arc sweep
                }

                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(Color(0xFF6366F1), Color(0xFFF43F5E), Color(0xFF6366F1))
                    ),
                    startAngle = -90f,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    style = Stroke(width = 4.dp.toPx())
                )
            }
        }

        // Inner Shutter Button
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(
                    if (isEnabled) Color.White else Color.White.copy(alpha = 0.3f)
                )
                .clickable(enabled = isEnabled) { onClick() }
        ) {
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(CircleShape)
                    .background(Color.Black)
                    .align(Alignment.Center)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(if (isEnabled) Color.White else Color.Gray)
                        .align(Alignment.Center)
                )
            }
        }
    }
}

// Phase 2 Additions: Video Record Button Composable
@Composable
fun VideoRecordShutter(
    isRecording: Boolean,
    onClick: () -> Unit
) {
    val sizePercent by animateFloatAsState(
        targetValue = if (isRecording) 0.5f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
    )
    val outerRingColor by animateColorAsState(
        targetValue = if (isRecording) Color.Red else Color.White,
        animationSpec = tween(500)
    )

    Box(
        modifier = Modifier.size(88.dp),
        contentAlignment = Alignment.Center
    ) {
        // Draw standard surrounding video outer ring
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = outerRingColor,
                radius = size.minDimension / 2 - 4.dp.toPx(),
                style = Stroke(width = 4.dp.toPx())
            )
        }

        // Inner video record square/circle button
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp * sizePercent)
                    .clip(if (isRecording) RoundedCornerShape(8.dp) else CircleShape)
                    .background(Color.Red)
                    .clickable { onClick() }
            )
        }
    }
}

@Composable
fun DebugDashboardSheet(
    cameraId: String,
    jpegR: Boolean,
    currentExtensionName: String,
    zoomRatio: Float,
    maxZoom: Float,
    extensionStrength: Int,
    isExtensionStrengthAvailable: Boolean,
    isPostviewAvailable: Boolean,
    isCaptureProcessProgressAvailable: Boolean,
    estimatedLatencyMs: Long,
    activeSizesString: String,
    cameraCharacteristics: CameraCharacteristics?,
    
    // Phase 2 Dashboard telemetries
    cameraMode: String,
    isRecording: Boolean,
    exposureValue: Int,
    exposureRangeMin: Int,
    exposureRangeMax: Int,
    isExposureSupported: Boolean,
    isOisSupported: Boolean,
    activeStabilizationMode: String,
    isStabilizationEnabled: Boolean,
    onStabilizationToggle: () -> Unit,
    isHdrVideoSupported: Boolean,
    isHdrVideoEnabled: Boolean,
    onHdrVideoToggle: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp)
    ) {
        // Drag Indicator bar
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.Gray.copy(alpha = 0.5f))
                .align(Alignment.CenterHorizontally)
        )

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "Camera Diagnostics & Audit",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Text(
            text = "Real-time telemetry and hardware characteristic values.",
            fontSize = 12.sp,
            color = Color.Gray,
            modifier = Modifier.padding(top = 2.dp, bottom = 24.dp)
        )

        Divider(color = Color.DarkGray.copy(alpha = 0.5f), modifier = Modifier.padding(bottom = 16.dp))

        // Grid configurations
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                DashboardItem("Active Camera ID", cameraId)
                DashboardItem("Active Session", if (cameraMode == "PHOTO") "Extension (Photo)" else "Standard (Video)")
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                val outputFormatStr = if (cameraMode == "PHOTO") {
                    if (jpegR) "JPEG_R (Ultra HDR)" else "JPEG / YUV"
                } else {
                    if (isHdrVideoSupported && isHdrVideoEnabled) "MPEG_4 (HEVC 10-bit HLG)" else "MPEG_4 (H.264/AAC)"
                }
                DashboardItem("Output Format", outputFormatStr)
                DashboardItem("Current Zoom", "%.2fx / %.1fx".format(zoomRatio, maxZoom))
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                DashboardItem("Selected Extension", if (cameraMode == "PHOTO") currentExtensionName else "Bypassed (Video)")
                DashboardItem("Recording Status", if (cameraMode == "VIDEO") (if (isRecording) "RECORDING" else "IDLE") else "N/A (Photo Mode)")
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                DashboardItem(
                    "Exposure Comp.", 
                    if (isExposureSupported) "EV Index: $exposureValue (Range: $exposureRangeMin to $exposureRangeMax)" else "OEM Locked"
                )
                DashboardItem("Strength Modifiable", if (cameraMode == "PHOTO" && isExtensionStrengthAvailable) "Yes (Value: $extensionStrength%)" else "No")
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                DashboardItem("Postview Support", if (cameraMode == "PHOTO" && isPostviewAvailable) "Available" else "Unsupported")
                DashboardItem("Process Progress API", if (cameraMode == "PHOTO" && isCaptureProcessProgressAvailable) "Supported" else "Legacy (Time-based)")
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                DashboardItem("Active Resolutions", activeSizesString)
                DashboardItem(
                    "Sensor Orientation", 
                    cameraCharacteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION)?.toString() ?: "N/A"
                )
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                DashboardItem("Video Stabilization", if (cameraMode == "VIDEO") (if (isStabilizationEnabled) activeStabilizationMode else "Off (Disabled)") else "N/A (Photo Mode)")
                DashboardItem("OIS Hardware", if (isOisSupported) "Supported (Auto-On)" else "Unsupported")
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                DashboardItem("Video HDR Support", if (isHdrVideoSupported) "HLG10 Supported" else "Unsupported")
                DashboardItem("Active Color Range", if (cameraMode == "VIDEO" && isHdrVideoSupported && isHdrVideoEnabled) "10-bit BT.2020 HLG" else "8-bit Rec.709 SDR")
            }
            if (cameraMode == "VIDEO") {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.width(160.dp)) {
                        Text(text = "STABILIZATION TOGGLE", fontSize = 10.sp, color = Color.Gray, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(text = if (isStabilizationEnabled) "Active & On" else "Disabled (Tap to turn on)", fontSize = 13.sp, color = if (isStabilizationEnabled) Color(0xFF10B981) else Color.Gray, fontWeight = FontWeight.SemiBold)
                    }
                    Switch(
                        checked = isStabilizationEnabled,
                        onCheckedChange = { onStabilizationToggle() },
                        enabled = !isRecording,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF10B981),
                            checkedTrackColor = Color(0xFF10B981).copy(alpha = 0.5f),
                            uncheckedThumbColor = Color.Gray,
                            uncheckedTrackColor = Color.DarkGray
                        )
                    )
                }
            }
            if (cameraMode == "VIDEO" && isHdrVideoSupported) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.width(160.dp)) {
                        Text(text = "HDR VIDEO (10-BIT HEVC)", fontSize = 10.sp, color = Color.Gray, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(text = if (isHdrVideoEnabled) "HLG10 Enabled" else "Disabled (Tap to turn on)", fontSize = 13.sp, color = if (isHdrVideoEnabled) Color(0xFFEC4899) else Color.Gray, fontWeight = FontWeight.SemiBold)
                    }
                    Switch(
                        checked = isHdrVideoEnabled,
                        onCheckedChange = { onHdrVideoToggle() },
                        enabled = !isRecording,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFFEC4899),
                            checkedTrackColor = Color(0xFFEC4899).copy(alpha = 0.5f),
                            uncheckedThumbColor = Color.Gray,
                            uncheckedTrackColor = Color.DarkGray
                        )
                    )
                }
            }
        }
        
        Spacer(modifier = Modifier.height(32.dp))
    }
}

@Composable
fun DashboardItem(title: String, value: String) {
    Column(modifier = Modifier.width(160.dp)) {
        Text(text = title.uppercase(), fontSize = 10.sp, color = Color.Gray, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = value, fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun CustomVerticalSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier
) {
    // Local state to keep track of smooth drag position
    var sliderPosition by remember(value) { mutableStateOf(value) }
    
    // Keep local position in sync if the external value changes (e.g. reset to 0)
    LaunchedEffect(value) {
        sliderPosition = value
    }

    BoxWithConstraints(
        modifier = modifier
            .pointerInput(valueRange) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val y = offset.y.coerceIn(0f, size.height.toFloat())
                        val fraction = 1f - (y / size.height.toFloat())
                        val newValue = (valueRange.start + fraction * (valueRange.endInclusive - valueRange.start))
                            .coerceIn(valueRange.start, valueRange.endInclusive)
                        sliderPosition = newValue
                        
                        val roundedNew = newValue.roundToInt().toFloat()
                        if (roundedNew.roundToInt() != value.roundToInt()) {
                            onValueChange(roundedNew)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val y = change.position.y.coerceIn(0f, size.height.toFloat())
                        val fraction = 1f - (y / size.height.toFloat())
                        val newValue = (valueRange.start + fraction * (valueRange.endInclusive - valueRange.start))
                            .coerceIn(valueRange.start, valueRange.endInclusive)
                        sliderPosition = newValue
                        
                        val roundedNew = newValue.roundToInt().toFloat()
                        if (roundedNew.roundToInt() != value.roundToInt()) {
                            onValueChange(roundedNew)
                        }
                    }
                )
            }
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    val y = offset.y.coerceIn(0f, size.height.toFloat())
                    val fraction = 1f - (y / size.height.toFloat())
                    val newValue = (valueRange.start + fraction * (valueRange.endInclusive - valueRange.start))
                        .coerceIn(valueRange.start, valueRange.endInclusive)
                    sliderPosition = newValue
                    
                    val roundedNew = newValue.roundToInt().toFloat()
                    onValueChange(roundedNew)
                }
            }
    ) {
        val heightPx = constraints.maxHeight.toFloat()
        val range = valueRange.endInclusive - valueRange.start
        
        // Use sliderPosition for smooth visual feedback
        val fraction = if (range > 0f) {
            ((sliderPosition - valueRange.start) / range).coerceIn(0f, 1f)
        } else {
            0.5f
        }
        
        val thumbY = heightPx * (1f - fraction)
        val thumbYDp = with(LocalDensity.current) { thumbY.toDp() }
        
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            // Track background
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.2f))
            )
            
            // Active track highlight (from the neutral center EV 0.0 to current visual sliderPosition)
            val centerFraction = if (range > 0f) {
                ((0f - valueRange.start) / range).coerceIn(0f, 1f)
            } else {
                0.5f
            }
            val centerY = heightPx * (1f - centerFraction)
            
            val activeHeight = kotlin.math.abs(centerY - thumbY)
            val activeTop = kotlin.math.min(centerY, thumbY)
            
            Box(
                modifier = Modifier
                    .offset(y = with(LocalDensity.current) { activeTop.toDp() })
                    .width(6.dp)
                    .height(with(LocalDensity.current) { activeHeight.toDp() })
                    .clip(CircleShape)
                    .background(Color(0xFF818CF8))
            )
            
            // Center indicator tick mark (EV 0.0)
            Box(
                modifier = Modifier
                    .offset(y = with(LocalDensity.current) { centerY.toDp() } - 1.dp)
                    .width(20.dp)
                    .height(2.dp)
                    .background(Color.White.copy(alpha = 0.5f))
            )
            
            // Sliding thumb
            Box(
                modifier = Modifier
                    .offset(y = thumbYDp - 14.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (sliderPosition.roundToInt() == 0) Color.White else Color(0xFF6366F1)),
                contentAlignment = Alignment.Center
            ) {
                if (sliderPosition.roundToInt() != 0) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                }
            }
        }
    }
}
