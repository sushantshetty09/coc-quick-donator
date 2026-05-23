package com.coc.autodonator

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Point
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.coc.autodonator.models.CalibrationData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

class BotService : LifecycleService() {

    companion object {
        private const val TAG = "BotService"
        private const val NOTIFICATION_CHANNEL_ID = "BotServiceChannel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "ACTION_START"
        const val ACTION_STOP = "ACTION_STOP"
        const val ACTION_STATUS_CHANGED = "ACTION_STATUS_CHANGED"

        const val EXTRA_RESULT_CODE = "EXTRA_RESULT_CODE"
        const val EXTRA_RESULT_DATA = "EXTRA_RESULT_DATA"

        const val STATUS_STOPPED = "STOPPED"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_PAUSED = "PAUSED"
    }

    private val binder = BotBinder()
    private var botJob: Job? = null
    
    var botStatus: String = STATUS_STOPPED
        private set(value) {
            field = value
            sendBroadcast(Intent(ACTION_STATUS_CHANGED))
        }

    var donationCount: Int = 0
        private set

    var elapsedSeconds: Long = 0L
        private set

    private lateinit var configManager: ConfigManager
    private lateinit var templateMatcher: TemplateMatcher
    private var screenCaptureManager: ScreenCaptureManager? = null
    private var mediaProjection: MediaProjection? = null

    private var lastSeenPoint: Point? = null
    private var autoLeaveStarted = false
    private var startTimeMs = 0L

    inner class BotBinder : Binder() {
        fun getService(): BotService = this@BotService
    }

    override fun onCreate() {
        super.onCreate()
        configManager = ConfigManager(this)
        templateMatcher = TemplateMatcher(this, configManager)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val action = intent?.action
        if (action == ACTION_START) {
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            val resultData: Intent? = intent.getParcelableExtra(EXTRA_RESULT_DATA)
            if (resultCode != 0 && resultData != null) {
                startBot(resultCode, resultData)
            } else {
                Log.e(TAG, "MediaProjection inputs missing in StartCommand")
                stopSelf()
            }
        } else if (action == ACTION_STOP) {
            stopBot()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return binder
    }

    private fun startBot(resultCode: Int, resultData: Intent) {
        if (botStatus != STATUS_STOPPED) return

        logAction("Starting Quick Donator bot...")
        val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mpManager.getMediaProjection(resultCode, resultData)

        if (mediaProjection == null) {
            logAction("Failed to get MediaProjection")
            stopSelf()
            return
        }

        // Setup Foreground Notification
        val notification = createNotification("Bot starting...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        // Setup ScreenCaptureManager
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        screenCaptureManager = ScreenCaptureManager(mediaProjection!!, width, height, density)

        donationCount = 0
        elapsedSeconds = 0
        autoLeaveStarted = false
        startTimeMs = System.currentTimeMillis()
        botStatus = STATUS_RUNNING

        // Start Floating Panel
        OverlayPanel.show(this)

        // Main Loop
        botJob = lifecycleScope.launch(Dispatchers.Default) {
            while (botStatus == STATUS_RUNNING || botStatus == STATUS_PAUSED) {
                if (botStatus == STATUS_PAUSED) {
                    delay(500)
                    continue
                }

                try {
                    runLoopStep()
                } catch (e: Exception) {
                    Log.e(TAG, "Error in bot loop step: ${e.message}", e)
                }

                // Check auto-leave timer
                elapsedSeconds = (System.currentTimeMillis() - startTimeMs) / 1000
                if (configManager.autoLeaveEnabled && !autoLeaveStarted) {
                    val limitSecs = configManager.autoLeaveMinutes * 60
                    if (elapsedSeconds >= limitSecs) {
                        triggerAutoLeave()
                    }
                }

                delay(configManager.captureIntervalMs)
            }
        }

        // Start timer task for updates
        lifecycleScope.launch(Dispatchers.Main) {
            while (botStatus == STATUS_RUNNING || botStatus == STATUS_PAUSED) {
                if (botStatus == STATUS_RUNNING) {
                    elapsedSeconds = (System.currentTimeMillis() - startTimeMs) / 1000
                    updateNotification("Running: $donationCount donations | Time: ${formatElapsedTime()}")
                }
                delay(1000)
            }
        }
    }

    private suspend fun runLoopStep() {
        val capture = screenCaptureManager ?: return
        val frame = capture.captureFrame() ?: return

        // Step 1: Detect donation request bubble in clan chat region
        val requestPoint = templateMatcher.findMatch(frame, "request_bubble")
        if (requestPoint == null) {
            frame.recycle()
            return
        }

        // Skip duplicate / same bubble to prevent rapid double-tapping
        if (lastSeenPoint != null && distance(requestPoint, lastSeenPoint!!) < 50) {
            frame.recycle()
            return
        }

        logAction("Detected clan chat request bubble at (${requestPoint.x}, ${requestPoint.y})")
        
        // Step 2: Tap request bubble
        withContext(Dispatchers.Main) {
            BotAccessibilityService.tap(requestPoint)
        }
        
        // Step 3: Wait for donate popup to open (250ms)
        delay(250)
        
        val frame2 = capture.captureFrame()
        if (frame2 == null) {
            frame.recycle()
            return
        }

        var slotsUsed = 0
        val troopList = configManager.troopList

        // Step 4: Scan and tap available troop tiles
        for (troop in troopList) {
            if (!troop.enabled) continue

            val troopName = troop.name.lowercase(Locale.ROOT)
            val troopPoint = templateMatcher.findMatch(frame2, "troop_$troopName")
            
            if (troopPoint != null) {
                logAction("Found troop tile for ${troop.name}, donating...")
                for (s in 0 until troop.maxSlots) {
                    withContext(Dispatchers.Main) {
                        BotAccessibilityService.tap(troopPoint)
                    }
                    delay(100)
                    slotsUsed++
                }
            }
        }

        if (slotsUsed > 0) {
            // Step 5: Find and tap Donate green button
            val donateBtn = templateMatcher.findMatch(frame2, "donate_button")
            if (donateBtn != null) {
                logAction("Tapping green Donate button at (${donateBtn.x}, ${donateBtn.y})")
                withContext(Dispatchers.Main) {
                    BotAccessibilityService.tap(donateBtn)
                }
                donationCount++
                lastSeenPoint = requestPoint
            } else {
                logAction("Troops tapped but green Donate button not found")
            }
        } else {
            logAction("No enabled/matching troops found on screen")
            // Tap outside or close popup if needed; normally player taps or next step handles
        }

        frame.recycle()
        frame2.recycle()

        // Step 6: Jitter/Random human delay
        val jitter = Random.nextLong(configManager.jitterMinMs, configManager.jitterMaxMs)
        delay(jitter)
    }

    private fun triggerAutoLeave() {
        autoLeaveStarted = true
        logAction("Auto-leave triggered! Performing navigation...")
        lifecycleScope.launch(Dispatchers.Main) {
            val cal = configManager.loadCalibration()
            if (cal == null) {
                logAction("Auto-leave failed: Screen calibration not found")
                stopBot()
                return@launch
            }

            // Perform sequence: Clan tab -> Clan Name -> Settings Gear -> Leave Clan -> Confirm
            cal.clanTab?.let {
                BotAccessibilityService.tap(configManager.calibrationPointToPoint(it)!!)
                delay(400)
            }
            cal.settingsGear?.let {
                BotAccessibilityService.tap(configManager.calibrationPointToPoint(it)!!)
                delay(500)
            }
            cal.leaveClan?.let {
                BotAccessibilityService.tap(configManager.calibrationPointToPoint(it)!!)
                delay(500)
            }
            cal.confirmLeave?.let {
                BotAccessibilityService.tap(configManager.calibrationPointToPoint(it)!!)
                delay(400)
            }

            logAction("Auto-leave finished. Stopping bot service.")
            stopBot()
        }
    }

    fun pauseBot() {
        if (botStatus == STATUS_RUNNING) {
            botStatus = STATUS_PAUSED
            logAction("Bot Paused")
            updateNotification("Paused")
        }
    }

    fun resumeBot() {
        if (botStatus == STATUS_PAUSED) {
            botStatus = STATUS_RUNNING
            logAction("Bot Resumed")
        }
    }

    fun stopBot() {
        if (botStatus == STATUS_STOPPED) return
        logAction("Stopping bot service...")
        botStatus = STATUS_STOPPED
        botJob?.cancel()
        botJob = null

        screenCaptureManager?.stop()
        screenCaptureManager = null

        mediaProjection?.stop()
        mediaProjection = null

        OverlayPanel.hide(this)
        stopForeground(true)
        stopSelf()
    }

    private fun distance(p1: Point, p2: Point): Double {
        val dx = (p1.x - p2.x).toDouble()
        val dy = (p1.y - p2.y).toDouble()
        return Math.sqrt(dx * dx + dy * dy)
    }

    private fun logAction(action: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val entry = "[$time] $action"
        configManager.addLog(entry)
        Log.i(TAG, action)
        
        // Broadcast log updates to anyone listening
        sendBroadcast(Intent("com.coc.autodonator.LOG_UPDATED"))
    }

    fun formatElapsedTime(): String {
        val mins = elapsedSeconds / 60
        val secs = elapsedSeconds % 60
        return String.format(Locale.ROOT, "%d:%02d", mins, secs)
    }

    override fun onDestroy() {
        stopBot()
        super.onDestroy()
    }

    // --- Notification Helpers ---

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "CoC Quick Donator Bot Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(contentText: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("CoC Quick Donator")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_media_play) // Standard system play icon for fallback
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, createNotification(text))
    }
}
