package com.coc.autodonator

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coc.autodonator.models.CalibrationData
import com.coc.autodonator.models.CalibrationPoint
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

class CalibrationActivity : ComponentActivity() {

    companion object {
        private const val TAG = "CalibrationActivity"
        const val EXTRA_RESULT_CODE = "EXTRA_RESULT_CODE"
        const val EXTRA_RESULT_DATA = "EXTRA_RESULT_DATA"
    }

    private lateinit var configManager: ConfigManager
    private lateinit var templateMatcher: TemplateMatcher
    
    private var screenshot: Bitmap? by mutableStateOf(null)
    private var matchBoxes by mutableStateOf<List<MatchBox>>(emptyList())
    private var testMatchActive by mutableStateOf(false)

    // Result projection data passed from MainActivity
    private var projResultCode = 0
    private var projResultData: Intent? = null
    private var mediaProjection: MediaProjection? = null

    data class MatchBox(
        val name: String,
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val confidence: Float
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configManager = ConfigManager(this)
        templateMatcher = TemplateMatcher(this, configManager)

        projResultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        projResultData = intent.getParcelableExtra(EXTRA_RESULT_DATA)

        if (projResultCode != 0 && projResultData != null) {
            captureScreenshot()
        } else {
            // Ask for media projection first if not passed
            requestMediaProjection()
        }

        setContent {
            MaterialTheme {
                CalibrationScreen(
                    screenshot = screenshot,
                    onCalibrateFinished = { data ->
                        configManager.saveCalibration(data)
                        Toast.makeText(this, "Calibration Saved!", Toast.LENGTH_SHORT).show()
                        finish()
                    },
                    onBack = { finish() },
                    onTestMatch = { triggerTestMatch() },
                    matchBoxes = matchBoxes,
                    testMatchActive = testMatchActive
                )
            }
        }
    }

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            projResultCode = result.resultCode
            projResultData = result.data
            captureScreenshot()
        } else {
            Toast.makeText(this, "Screen capture permission required for calibration", Toast.LENGTH_LONG).show()
        }
    }

    private fun requestMediaProjection() {
        val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpManager.createScreenCaptureIntent())
    }

    private fun captureScreenshot() {
        val code = projResultCode
        val data = projResultData ?: return

        val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mpManager.getMediaProjection(code, data) ?: return
        mediaProjection = projection

        val metrics = DisplayMetrics()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm.defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        val thread = HandlerThread("CalibCaptureThread").apply { start() }
        val handler = Handler(thread.looper)

        // Capture 1 frame
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val display = projection.createVirtualDisplay(
            "CalibCapture",
            width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, handler
        )

        handler.postDelayed({
            var image: android.media.Image? = null
            try {
                image = reader.acquireLatestImage()
                if (image != null) {
                    val planes = image.planes
                    val buffer = planes[0].buffer
                    val pixelStride = planes[0].pixelStride
                    val rowStride = planes[0].rowStride
                    val rowPadding = rowStride - width * pixelStride

                    val bitmap = Bitmap.createBitmap(
                        width + rowPadding / pixelStride,
                        height,
                        Bitmap.Config.ARGB_8888
                    )
                    bitmap.copyPixelsFromBuffer(buffer)

                    val cropped = if (rowPadding > 0) {
                        Bitmap.createBitmap(bitmap, 0, 0, width, height)
                    } else {
                        bitmap
                    }

                    runOnUiThread {
                        screenshot = cropped
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed capturing screenshot: ${e.message}", e)
            } finally {
                image?.close()
                display?.release()
                reader.close()
                projection.stop()
                thread.quitSafely()
            }
        }, 600) // Delay to let virtual display attach
    }

    private fun triggerTestMatch() {
        val screen = screenshot
        if (screen == null) {
            Toast.makeText(this, "Capture a screenshot first", Toast.LENGTH_SHORT).show()
            return
        }

        testMatchActive = true
        matchBoxes = emptyList()

        val templates = mutableListOf(
            "request_bubble",
            "donate_button",
            "clan_tab",
            "settings_gear",
            "leave_clan"
        )
        
        // Scan for loaded troop config templates too
        configManager.troopList.forEach {
            templates.add("troop_${it.name.lowercase(Locale.ROOT)}")
        }

        val found = mutableListOf<MatchBox>()
        templates.forEach { temp ->
            val match = templateMatcher.findMatchDetails(screen, temp)
            if (match != null && match.confidence >= configManager.matchThreshold) {
                found.add(
                    MatchBox(
                        name = temp,
                        x = match.x,
                        y = match.y,
                        width = match.width,
                        height = match.height,
                        confidence = match.confidence
                    )
                )
            }
        }

        matchBoxes = found
        if (found.isEmpty()) {
            Toast.makeText(this, "No template matches found above threshold", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Matched ${found.size} items!", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun CalibrationScreen(
    screenshot: Bitmap?,
    onCalibrateFinished: (CalibrationData) -> Unit,
    onBack: () -> Unit,
    onTestMatch: () -> Unit,
    matchBoxes: List<CalibrationActivity.MatchBox>,
    testMatchActive: Boolean
) {
    val steps = listOf(
        "Tap where the donation request bubble appears (Clan chat region)",
        "Tap the Donate button location (Green button in popups)",
        "Tap the Clan tab in bottom nav",
        "Tap the Clan settings gear icon",
        "Tap Leave Clan button",
        "Tap Confirm Leave button"
    )

    var currentStepIdx by remember { mutableStateOf(0) }
    val points = remember { mutableStateListOf<Point>() }

    val currentPrompt = if (currentStepIdx < steps.size) steps[currentStepIdx] else "Calibration complete!"

    Box(modifier = Modifier.fillMaxSize()) {
        if (screenshot != null) {
            // Draw Fullscreen Screenshot
            Image(
                bitmap = screenshot.asImageBitmap(),
                contentDescription = "Device screenshot",
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(currentStepIdx) {
                        detectTapGestures { offset ->
                            if (currentStepIdx < steps.size) {
                                points.add(Point(offset.x.toInt(), offset.y.toInt()))
                                currentStepIdx++
                            }
                        }
                    },
                contentScale = ContentScale.FillBounds
            )

            // Draw overlay pointers & matching boxes
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Draw existing calibration markers
                points.forEachIndexed { index, point ->
                    drawCircle(
                        color = Color.Red,
                        radius = 16f,
                        center = Offset(point.x.toFloat(), point.y.toFloat())
                    )
                    // Draw step indicator number
                    // Since text drawing in Canvas is complex, we just highlight with circles.
                }

                // Draw template matches from "Test Match"
                if (testMatchActive) {
                    matchBoxes.forEach { box ->
                        drawRect(
                            color = Color.Green,
                            topLeft = Offset(box.x.toFloat(), box.y.toFloat()),
                            size = androidx.compose.ui.geometry.Size(box.width.toFloat(), box.height.toFloat()),
                            style = Stroke(width = 4f)
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Color.White)
            }
        }

        // Calibration Prompt Overlay (Docked Top)
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xDD212121)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .align(Alignment.TopCenter)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = currentPrompt,
                    color = Color.White,
                    fontSize = 15.sp
                )
                
                if (currentStepIdx < steps.size) {
                    Text(
                        text = "Step ${currentStepIdx + 1} of ${steps.size}",
                        color = Color.LightGray,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }

                    if (currentStepIdx > 0) {
                        Button(
                            onClick = {
                                points.removeAt(points.size - 1)
                                currentStepIdx--
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray)
                        ) {
                            Text("Undo", color = Color.White)
                        }
                    }

                    Button(
                        onClick = onTestMatch,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3F51B5))
                    ) {
                        Text("Test Match", color = Color.White)
                    }

                    if (currentStepIdx >= steps.size) {
                        Button(
                            onClick = {
                                val calData = CalibrationData(
                                    requestBubble = CalibrationPoint(points[0].x, points[0].y),
                                    donateButton = CalibrationPoint(points[1].x, points[1].y),
                                    clanTab = CalibrationPoint(points[2].x, points[2].y),
                                    settingsGear = CalibrationPoint(points[3].x, points[3].y),
                                    leaveClan = CalibrationPoint(points[4].x, points[4].y),
                                    confirmLeave = CalibrationPoint(points[5].x, points[5].y)
                                )
                                onCalibrateFinished(calData)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                        ) {
                            Icon(Icons.Default.Check, contentDescription = "Save", tint = Color.White)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save", color = Color.White)
                        }
                    }
                }
            }
        }
    }
}
