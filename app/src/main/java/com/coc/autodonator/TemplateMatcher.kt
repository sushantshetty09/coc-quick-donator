package com.coc.autodonator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import android.util.Log
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.InputStream

class TemplateMatcher(private val context: Context, private val configManager: ConfigManager) {

    companion object {
        private const val TAG = "TemplateMatcher"
    }

    private val templateCache = mutableMapOf<String, Mat>()
    private var isInitialized = false

    init {
        try {
            isInitialized = OpenCVLoader.initDebug()
            if (isInitialized) {
                Log.d(TAG, "OpenCV successfully initialized")
            } else {
                Log.e(TAG, "OpenCV initialization failed")
            }
        } catch (e: Exception) {
            Log.e(TAG, "OpenCV Loader Error: ${e.message}", e)
        }
    }

    /**
     * Finds the center coordinates of a template image on the screen bitmap.
     * Returns null if not found or if the confidence score is below the threshold.
     */
    fun findMatch(screen: Bitmap, templateName: String): Point? {
        if (!isInitialized) {
            Log.e(TAG, "OpenCV not initialized, skipping match")
            return null
        }

        val templateMat = getTemplateMat(templateName) ?: return null
        val screenMat = Mat()

        try {
            // Convert screen Bitmap to Mat
            Utils.bitmapToMat(screen, screenMat)

            // Convert to 3-channel or 4-channel matching format (BGR/BGRA or RGB/RGBA)
            // matchTemplate expects same depth and channel compatibility
            val result = Mat()
            Imgproc.matchTemplate(screenMat, templateMat, result, Imgproc.TM_CCOEFF_NORMED)

            val minMaxLocResult = Core.minMaxLoc(result)
            val maxVal = minMaxLocResult.maxVal
            val maxLoc = minMaxLocResult.maxLoc

            val threshold = configManager.matchThreshold.toDouble()
            Log.d(TAG, "Template: $templateName | Max value: $maxVal | Threshold: $threshold")

            if (maxVal >= threshold) {
                // Calculate the center point
                val centerX = maxLoc.x + templateMat.cols() / 2
                val centerY = maxLoc.y + templateMat.rows() / 2
                return Point(centerX.toInt(), centerY.toInt())
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in template matching: ${e.message}", e)
        } finally {
            screenMat.release()
        }
        return null
    }

    /**
     * Similar to findMatch, but returns details including matching bounding box and confidence score.
     * Useful for Test Match debug highlights.
     */
    fun findMatchDetails(screen: Bitmap, templateName: String): MatchResult? {
        if (!isInitialized) return null
        val templateMat = getTemplateMat(templateName) ?: return null
        val screenMat = Mat()
        try {
            Utils.bitmapToMat(screen, screenMat)
            val result = Mat()
            Imgproc.matchTemplate(screenMat, templateMat, result, Imgproc.TM_CCOEFF_NORMED)
            val minMaxLocResult = Core.minMaxLoc(result)
            val maxVal = minMaxLocResult.maxVal
            val maxLoc = minMaxLocResult.maxLoc
            
            return MatchResult(
                x = maxLoc.x.toInt(),
                y = maxLoc.y.toInt(),
                width = templateMat.cols(),
                height = templateMat.rows(),
                confidence = maxVal.toFloat()
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error in match details: ${e.message}", e)
        } finally {
            screenMat.release()
        }
        return null
    }

    private fun getTemplateMat(name: String): Mat? {
        val cached = templateCache[name]
        if (cached != null) return cached

        try {
            val assetPath = when {
                name.startsWith("troop_") -> "templates/troops/${name.removePrefix("troop_")}.png"
                else -> "templates/$name.png"
            }

            val inputStream: InputStream = context.assets.open(assetPath)
            val bitmap = BitmapFactory.decodeStream(inputStream)
            inputStream.close()

            if (bitmap == null) {
                Log.e(TAG, "Failed to decode template assets: $assetPath")
                return null
            }

            val mat = Mat()
            Utils.bitmapToMat(bitmap, mat)
            templateCache[name] = mat
            Log.d(TAG, "Loaded template: $name (${mat.cols()}x${mat.rows()})")
            return mat
        } catch (e: Exception) {
            Log.e(TAG, "Error loading template assets: $name, error: ${e.message}")
        }
        return null
    }

    data class MatchResult(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val confidence: Float
    )
}
