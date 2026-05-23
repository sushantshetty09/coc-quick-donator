package com.coc.autodonator

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.util.Log

class ScreenCaptureManager(
    private val mediaProjection: MediaProjection,
    private val width: Int,
    private val height: Int,
    private val densityDpi: Int
) {

    companion object {
        private const val TAG = "ScreenCaptureManager"
    }

    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null

    init {
        start()
    }

    @SuppressLint("WrongConstant")
    private fun start() {
        handlerThread = HandlerThread("ScreenCaptureThread").apply {
            start()
        }
        handler = Handler(handlerThread!!.looper)

        // Using RGBA_8888 for standard Bitmap compatibility
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)

        virtualDisplay = mediaProjection.createVirtualDisplay(
            "BotScreenCapture",
            width,
            height,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            handler
        )
        Log.d(TAG, "ScreenCaptureManager started. Size: ${width}x${height} @ ${densityDpi}dpi")
    }

    /**
     * Captures the latest frame from the VirtualDisplay.
     * Must be called from a background thread to prevent UI blocking.
     */
    fun captureFrame(): Bitmap? {
        val reader = imageReader ?: return null
        var image: Image? = null
        try {
            image = reader.acquireLatestImage()
            if (image == null) return null

            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - width * pixelStride

            // Handle row padding in virtual displays (common on Android devices)
            val bitmap = Bitmap.createBitmap(
                width + rowPadding / pixelStride,
                height,
                Bitmap.Config.ARGB_8888
            )
            buffer.rewind()
            bitmap.copyPixelsFromBuffer(buffer)

            // Crop to actual width and height to remove padding columns
            val croppedBitmap = if (rowPadding > 0) {
                val cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height)
                if (cropped != bitmap) {
                    bitmap.recycle()
                }
                cropped
            } else {
                bitmap
            }

            return croppedBitmap
        } catch (e: Exception) {
            Log.e(TAG, "Error acquiring/processing image: ${e.message}", e)
        } finally {
            image?.close()
        }
        return null
    }

    fun stop() {
        Log.d(TAG, "Stopping ScreenCaptureManager")
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        handlerThread?.quitSafely()
        handlerThread = null
        handler = null
    }
}
