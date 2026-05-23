package com.coc.autodonator

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Point
import android.util.Log
import android.view.accessibility.AccessibilityEvent

class BotAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "BotAccessibilityService"
        
        @Volatile
        private var instance: BotAccessibilityService? = null

        fun getInstance(): BotAccessibilityService? = instance

        fun tap(point: Point): Boolean {
            val service = instance ?: return false
            return service.performTap(point.x, point.y)
        }

        fun swipe(from: Point, to: Point, durationMs: Long): Boolean {
            val service = instance ?: return false
            return service.performSwipe(from, to, durationMs)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "BotAccessibilityService Connected")
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.d(TAG, "BotAccessibilityService Unbound")
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        Log.d(TAG, "BotAccessibilityService Destroyed")
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // We do not read nodes (CoC is OpenGL, no nodes)
    }

    override fun onInterrupt() {
        Log.d(TAG, "BotAccessibilityService Interrupted")
    }

    private fun performTap(x: Int, y: Int): Boolean {
        Log.d(TAG, "Injecting tap at ($x, $y)")
        val path = Path().apply {
            moveTo(x.toFloat(), y.toFloat())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50)) // 50ms human-like tap
            .build()

        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                super.onCompleted(gestureDescription)
                Log.d(TAG, "Tap completed")
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                super.onCancelled(gestureDescription)
                Log.d(TAG, "Tap cancelled")
            }
        }, null)
    }

    private fun performSwipe(from: Point, to: Point, durationMs: Long): Boolean {
        Log.d(TAG, "Injecting swipe from (${from.x}, ${from.y}) to (${to.x}, ${to.y}) over ${durationMs}ms")
        val path = Path().apply {
            moveTo(from.x.toFloat(), from.y.toFloat())
            lineTo(to.x.toFloat(), to.y.toFloat())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()

        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                super.onCompleted(gestureDescription)
                Log.d(TAG, "Swipe completed")
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                super.onCancelled(gestureDescription)
                Log.d(TAG, "Swipe cancelled")
            }
        }, null)
    }
}
