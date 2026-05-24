package com.example.android.camera2.extensions.utils

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.android.camera.utils.YuvByteBuffer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

object MediaSaver {
    private const val TAG = "MediaSaver"

    fun saveImage(context: Context, image: Image, jpegR: Boolean, isFrontCamera: Boolean = false): Uri? {
        val format = image.format
        val width = image.width
        val height = image.height

        var bytes = try {
            if (format == ImageFormat.JPEG || format == ImageFormat.JPEG_R) {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val data = ByteArray(buffer.limit())
                buffer.rewind()
                buffer.get(data)
                data
            } else if (format == ImageFormat.YUV_420_888) {
                // Convert YUV_420_888 to NV21 and compress to JPEG
                val yuvBuffer = YuvByteBuffer(image)
                val nv21Bytes = ByteArray(yuvBuffer.buffer.remaining())
                yuvBuffer.buffer.get(nv21Bytes)

                val out = ByteArrayOutputStream()
                val yuvImage = YuvImage(nv21Bytes, ImageFormat.NV21, width, height, null)
                yuvImage.compressToJpeg(Rect(0, 0, width, height), 95, out)
                out.toByteArray()
            } else {
                Log.w(TAG, "Unsupported image format: $format")
                return null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract image bytes", e)
            return null
        }

        if (isFrontCamera) {
            bytes = flipJpegBytes(bytes)
        }

        return saveBytesToMediaStore(context, bytes, "image/jpeg", jpegR)
    }

    private fun flipJpegBytes(bytes: ByteArray): ByteArray {
        return try {
            val inputStream = ByteArrayInputStream(bytes)
            val exif = ExifInterface(inputStream)
            val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            val rotationDegrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }

            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
            val matrix = Matrix().apply {
                if (rotationDegrees != 0) {
                    postRotate(rotationDegrees.toFloat())
                }
                postScale(-1f, 1f)
            }
            val flippedBitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            val out = ByteArrayOutputStream()
            flippedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            flippedBitmap.recycle()
            bitmap.recycle()
            out.toByteArray()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to flip JPEG image", e)
            bytes
        }
    }

    private fun saveBytesToMediaStore(context: Context, bytes: ByteArray, mimeType: String, jpegR: Boolean): Uri? {
        val resolver = context.contentResolver
        val filename = "IMG_${System.currentTimeMillis()}${if (jpegR) "_HDR" else ""}.jpg"
        
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Camera2Extensions")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues) ?: return null

        try {
            resolver.openOutputStream(uri)?.use { outputStream ->
                outputStream.write(bytes)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }
            Log.d(TAG, "Successfully saved image to MediaStore: $uri")
            return uri
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write bytes to MediaStore for URI: $uri", e)
            try {
                resolver.delete(uri, null, null)
            } catch (ex: Exception) {
                Log.e(TAG, "Failed to cleanup partially created MediaStore row", ex)
            }
            return null
        }
    }

    fun saveVideo(context: Context, videoFile: File): Uri? {
        val resolver = context.contentResolver
        val filename = "VID_${System.currentTimeMillis()}.mp4"
        
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Camera2Extensions")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues) ?: return null

        try {
            resolver.openOutputStream(uri)?.use { outputStream ->
                videoFile.inputStream().use { inputStream ->
                    inputStream.copyTo(outputStream)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }
            Log.d(TAG, "Successfully saved video to MediaStore: $uri")
            
            // Cleanup temporary sandboxed file
            try {
                videoFile.delete()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to delete temporary video file: ${videoFile.absolutePath}", e)
            }
            
            return uri
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write video to MediaStore for URI: $uri", e)
            try {
                resolver.delete(uri, null, null)
            } catch (ex: Exception) {
                Log.e(TAG, "Failed to cleanup partially created MediaStore row", ex)
            }
            return null
        }
    }

    fun fetchLastCapturedImageUri(context: Context): Uri? {
        val resolver = context.contentResolver
        
        var latestImageUri: Uri? = null
        var latestImageTime: Long = 0L
        var latestVideoUri: Uri? = null
        var latestVideoTime: Long = 0L

        // 1. Query latest image in Pictures/Camera2Extensions
        val imgProjection = arrayOf(MediaStore.Images.ImageColumns._ID, MediaStore.Images.ImageColumns.DATE_ADDED)
        val imgSelection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        } else {
            "${MediaStore.MediaColumns.DATA} LIKE ?"
        }
        val imgSelectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf("%Pictures/Camera2Extensions%")
        } else {
            arrayOf("%Camera2Extensions%")
        }
        
        try {
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                imgProjection,
                imgSelection,
                imgSelectionArgs,
                "${MediaStore.Images.ImageColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.ImageColumns._ID))
                    latestImageTime = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.ImageColumns.DATE_ADDED))
                    latestImageUri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString())
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query MediaStore for latest image thumbnail", e)
        }

        // 2. Query latest video in Movies/Camera2Extensions
        val vidProjection = arrayOf(MediaStore.Video.VideoColumns._ID, MediaStore.Video.VideoColumns.DATE_ADDED)
        val vidSelection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        } else {
            "${MediaStore.MediaColumns.DATA} LIKE ?"
        }
        val vidSelectionArgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf("%Movies/Camera2Extensions%")
        } else {
            arrayOf("%Camera2Extensions%")
        }

        try {
            resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                vidProjection,
                vidSelection,
                vidSelectionArgs,
                "${MediaStore.Video.VideoColumns.DATE_ADDED} DESC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Video.VideoColumns._ID))
                    latestVideoTime = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Video.VideoColumns.DATE_ADDED))
                    latestVideoUri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString())
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query MediaStore for latest video thumbnail", e)
        }

        // Return the most recent media URI
        return if (latestImageTime >= latestVideoTime) {
            latestImageUri ?: latestVideoUri
        } else {
            latestVideoUri ?: latestImageUri
        }
    }
}
