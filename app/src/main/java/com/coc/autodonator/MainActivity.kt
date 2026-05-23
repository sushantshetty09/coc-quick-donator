package com.coc.autodonator

import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.coc.autodonator.models.TroopConfig
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private lateinit var configManager: ConfigManager
    private var botService: BotService? = null
    private var isBound = false

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as BotService.BotBinder
            botService = binder.getService()
            isBound = true
            // Trigger status refresh
            statusUpdateTrigger.value++
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            botService = null
            isBound = false
            statusUpdateTrigger.value++
        }
    }

    private val statusUpdateTrigger = mutableStateOf(0)
    private var projectionIntentData: Intent? = null
    private var projectionResultCode = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configManager = ConfigManager(this)

        // Bind to service to track live status
        val intent = Intent(this, BotService::class.java)
        bindService(intent, serviceConnection, BIND_AUTO_CREATE)

        // Register receiver for logs
        val filter = IntentFilter().apply {
            addAction("com.coc.autodonator.LOG_UPDATED")
            addAction(BotService.ACTION_STATUS_CHANGED)
        }
        registerReceiver(updateReceiver, filter, Context.RECEIVER_EXPORTED)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFFFB300),
                    secondary = Color(0xFFFF8F00),
                    background = Color(0xFF121212),
                    surface = Color(0xFF1E1E1E),
                    onPrimary = Color.Black,
                    onSecondary = Color.Black
                )
            ) {
                MainLayout()
            }
        }
    }

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            statusUpdateTrigger.value++
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
        }
        unregisterReceiver(updateReceiver)
    }

    // Media projection launcher
    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            projectionResultCode = result.resultCode
            projectionIntentData = result.data
            startBotService()
        } else {
            Toast.makeText(this, "Screen capture permission rejected", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startBotService() {
        val intent = Intent(this, BotService::class.java).apply {
            action = BotService.ACTION_START
            putExtra(BotService.EXTRA_RESULT_CODE, projectionResultCode)
            putExtra(BotService.EXTRA_RESULT_DATA, projectionIntentData)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopBotService() {
        val intent = Intent(this, BotService::class.java).apply {
            action = BotService.ACTION_STOP
        }
        startService(intent)
    }

    // UI layouts and tabs
    @Composable
    fun MainLayout() {
        var selectedTab by remember { mutableStateOf(0) }
        val tabs = listOf("Setup", "Troops", "Settings", "Log")

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF121212))
        ) {
            // Header with rich styling
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xFFFF8F00), Color(0xFFFFB300))
                        )
                    )
                    .padding(horizontal = 24.dp, vertical = 20.dp)
            ) {
                Text(
                    text = "CoC Quick Donator",
                    color = Color.Black,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // TabRow
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color(0xFF1E1E1E),
                contentColor = Color(0xFFFFB300)
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title, fontSize = 14.sp) }
                    )
                }
            }

            // Screen content
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                // Read state updates
                val trigger = statusUpdateTrigger.value
                val isRunning = botService?.botStatus == BotService.STATUS_RUNNING
                val isPaused = botService?.botStatus == BotService.STATUS_PAUSED
                val donations = botService?.donationCount ?: 0

                when (selectedTab) {
                    0 -> SetupScreen(
                        isRunning = isRunning || isPaused,
                        onStart = {
                            val mpManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
                            projectionLauncher.launch(mpManager.createScreenCaptureIntent())
                        },
                        onStop = { stopBotService() }
                    )
                    1 -> TroopsScreen()
                    2 -> SettingsScreen()
                    3 -> LogScreen()
                }
            }
        }
    }

    @Composable
    fun SetupScreen(isRunning: Boolean, onStart: () -> Unit, onStop: () -> Unit) {
        val context = LocalContext.current
        var overlayGranted by remember { mutableStateOf(false) }
        var accessGranted by remember { mutableStateOf(false) }
        var notificationGranted by remember { mutableStateOf(false) }

        // Refresh permissions state
        LaunchedEffect(Unit) {
            overlayGranted = Settings.canDrawOverlays(context)
            accessGranted = BotAccessibilityService.getInstance() != null
            notificationGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        val requestNotificationLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            notificationGranted = isGranted
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "System Permissions Checklist",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Start)
            )
            Spacer(modifier = Modifier.height(12.dp))

            // 1. SYSTEM_ALERT_WINDOW overlay
            PermissionRow(
                title = "Display Floating Overlay",
                desc = "Required to show status HUD above Clash of Clans",
                isGranted = overlayGranted,
                onClickRequest = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                }
            )

            // 2. ACCESSIBILITY_SERVICE
            PermissionRow(
                title = "Accessibility Gesture Injection",
                desc = "Required to automatically tap request bubbles and troop tiles",
                isGranted = accessGranted,
                onClickRequest = {
                    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    context.startActivity(intent)
                }
            )

            // 3. POST_NOTIFICATIONS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PermissionRow(
                    title = "Post Notifications",
                    desc = "Required to run foreground bot service reliably",
                    isGranted = notificationGranted,
                    onClickRequest = {
                        requestNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Calibration section
            Text(
                text = "Calibration Settings",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Start)
            )
            Spacer(modifier = Modifier.height(12.dp))

            val isCalibrated = configManager.isCalibrated()
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (isCalibrated) "Calibrated ✓" else "Not Calibrated ✗",
                            color = if (isCalibrated) Color(0xFF4CAF50) else Color(0xFFE91E63),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Calibrate touch locations before starting bot",
                            color = Color.Gray,
                            fontSize = 12.sp
                        )
                    }
                    Button(
                        onClick = {
                            val intent = Intent(context, CalibrationActivity::class.java).apply {
                                if (projectionIntentData != null) {
                                    putExtra(CalibrationActivity.EXTRA_RESULT_CODE, projectionResultCode)
                                    putExtra(CalibrationActivity.EXTRA_RESULT_DATA, projectionIntentData)
                                }
                            }
                            context.startActivity(intent)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFB300))
                    ) {
                        Text("Calibrate", color = Color.Black)
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Bot Controller button
            if (isRunning) {
                Button(
                    onClick = onStop,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE91E63)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop Bot", tint = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Stop Quick Donator", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onStart,
                    enabled = overlayGranted && accessGranted && isCalibrated,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Start Bot", tint = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Start Quick Donator", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    @Composable
    fun PermissionRow(title: String, desc: String, isGranted: Boolean, onClickRequest: () -> Unit) {
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(text = desc, color = Color.Gray, fontSize = 11.sp, lineHeight = 14.sp)
                }
                Spacer(modifier = Modifier.width(8.dp))
                if (isGranted) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Granted",
                        tint = Color(0xFF4CAF50),
                        modifier = Modifier.size(28.dp)
                    )
                } else {
                    Button(
                        onClick = onClickRequest,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333333)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Grant", color = Color.White, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun TroopsScreen() {
        val context = LocalContext.current
        var troopList by remember { mutableStateOf(configManager.troopList) }
        var showAddDialog by remember { mutableStateOf(false) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Manage Donation Priorities",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row {
                    TextButton(onClick = {
                        // Scan assets/templates/troops and load any matching config
                        try {
                            val assets = context.assets.list("templates/troops") ?: emptyArray()
                            val currentNames = troopList.map { it.name.lowercase(Locale.ROOT) }.toSet()
                            val newTroops = mutableListOf<TroopConfig>()
                            assets.forEach { filename ->
                                if (filename.endsWith(".png")) {
                                    val name = filename.substringBeforeLast(".png")
                                    if (!currentNames.contains(name)) {
                                        newTroops.add(TroopConfig(name = name, minLevel = 1, maxSlots = 2, enabled = true))
                                    }
                                }
                            }
                            if (newTroops.isNotEmpty()) {
                                val updated = troopList.toMutableList().apply { addAll(newTroops) }
                                configManager.troopList = updated
                                troopList = updated
                                Toast.makeText(context, "Imported ${newTroops.size} troops!", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "No new troops found in assets", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(context, "Import error: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Icon(Icons.Default.CloudDownload, contentDescription = "Import", tint = Color(0xFFFFB300))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Import", color = Color(0xFFFFB300))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier.weight(1f)
            ) {
                itemsIndexed(troopList) { index, troop ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Priority index circle
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF333333)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = troop.name.replaceFirstChar { it.uppercase() },
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Min Lvl: ${troop.minLevel} | Max slots: ${troop.maxSlots}",
                                    color = Color.Gray,
                                    fontSize = 12.sp
                                )
                            }

                            // Priority Reorder Up/Down arrows
                            IconButton(
                                onClick = {
                                    if (index > 0) {
                                        val list = troopList.toMutableList()
                                        val temp = list[index]
                                        list[index] = list[index - 1]
                                        list[index - 1] = temp
                                        configManager.troopList = list
                                        troopList = list
                                    }
                                },
                                enabled = index > 0
                            ) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up", tint = if (index > 0) Color.White else Color.DarkGray)
                            }

                            IconButton(
                                onClick = {
                                    if (index < troopList.size - 1) {
                                        val list = troopList.toMutableList()
                                        val temp = list[index]
                                        list[index] = list[index + 1]
                                        list[index + 1] = temp
                                        configManager.troopList = list
                                        troopList = list
                                    }
                                },
                                enabled = index < troopList.size - 1
                            ) {
                                Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down", tint = if (index < troopList.size - 1) Color.White else Color.DarkGray)
                            }

                            // Toggle
                            Switch(
                                checked = troop.enabled,
                                onCheckedChange = { isChecked ->
                                    val list = troopList.toMutableList()
                                    list[index] = troop.copy(enabled = isChecked)
                                    configManager.troopList = list
                                    troopList = list
                                }
                            )

                            // Delete button
                            IconButton(onClick = {
                                val list = troopList.toMutableList().apply { removeAt(index) }
                                configManager.troopList = list
                                troopList = list
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFE91E63))
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { showAddDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFB300)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Troop", tint = Color.Black)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Troop Config", color = Color.Black)
            }
        }

        // Add Troop dialog
        if (showAddDialog) {
            var name by remember { mutableStateOf("") }
            var minLevel by remember { mutableStateOf("1") }
            var maxSlots by remember { mutableStateOf("4") }

            AlertDialog(
                onDismissRequest = { showAddDialog = false },
                title = { Text("Add Troop Configuration") },
                text = {
                    Column {
                        TextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Troop Name (e.g. dragon)") }
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        TextField(
                            value = minLevel,
                            onValueChange = { minLevel = it },
                            label = { Text("Min Level") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        TextField(
                            value = maxSlots,
                            onValueChange = { maxSlots = it },
                            label = { Text("Max Slots to Donate") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (name.isNotBlank()) {
                                val newTroop = TroopConfig(
                                    name = name.lowercase(Locale.ROOT).trim(),
                                    minLevel = minLevel.toIntOrNull() ?: 1,
                                    maxSlots = maxSlots.toIntOrNull() ?: 2,
                                    enabled = true
                                )
                                val list = troopList.toMutableList().apply { add(newTroop) }
                                configManager.troopList = list
                                troopList = list
                                showAddDialog = false
                            }
                        }
                    ) {
                        Text("Add")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }

    @Composable
    fun SettingsScreen() {
        var threshold by remember { mutableFloatStateOf(configManager.matchThreshold) }
        var interval by remember { mutableFloatStateOf(configManager.captureIntervalMs.toFloat()) }
        var jitterMin by remember { mutableStateOf(configManager.jitterMinMs.toString()) }
        var jitterMax by remember { mutableStateOf(configManager.jitterMaxMs.toString()) }
        var autoLeaveEnabled by remember { mutableStateOf(configManager.autoLeaveEnabled) }
        var autoLeaveMinutes by remember { mutableStateOf(configManager.autoLeaveMinutes.toString()) }

        val context = LocalContext.current

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(text = "Capture & Matching Settings", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(16.dp))

            // Match Threshold
            Text(text = "Match Threshold: ${(threshold * 100).roundToInt()}%", color = Color.LightGray, fontSize = 13.sp)
            Slider(
                value = threshold,
                onValueChange = {
                    threshold = it
                    configManager.matchThreshold = it
                },
                valueRange = 0.60f..0.95f,
                steps = 7,
                colors = SliderDefaults.colors(thumbColor = Color(0xFFFFB300), activeTrackColor = Color(0xFFFFB300))
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Capture Interval
            Text(text = "Capture Interval: ${interval.roundToInt()}ms", color = Color.LightGray, fontSize = 13.sp)
            Slider(
                value = interval,
                onValueChange = {
                    interval = it
                    configManager.captureIntervalMs = it.toLong()
                },
                valueRange = 100f..1000f,
                steps = 9,
                colors = SliderDefaults.colors(thumbColor = Color(0xFFFFB300), activeTrackColor = Color(0xFFFFB300))
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Jitter range input
            Text(text = "Jitter Delay Range (ms)", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                OutlinedTextField(
                    value = jitterMin,
                    onValueChange = {
                        jitterMin = it
                        it.toLongOrNull()?.let { minVal -> configManager.jitterMinMs = minVal }
                    },
                    label = { Text("Min Jitter (ms)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )

                OutlinedTextField(
                    value = jitterMax,
                    onValueChange = {
                        jitterMax = it
                        it.toLongOrNull()?.let { maxVal -> configManager.jitterMaxMs = maxVal }
                    },
                    label = { Text("Max Jitter (ms)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Auto Leave
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(text = "Auto-Leave Clan", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(text = "Automatically leaves the current clan after a period", color = Color.Gray, fontSize = 11.sp)
                }
                Switch(
                    checked = autoLeaveEnabled,
                    onCheckedChange = {
                        autoLeaveEnabled = it
                        configManager.autoLeaveEnabled = it
                    }
                )
            }

            if (autoLeaveEnabled) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = autoLeaveMinutes,
                    onValueChange = {
                        autoLeaveMinutes = it
                        it.toIntOrNull()?.let { minVal -> configManager.autoLeaveMinutes = minVal }
                    },
                    label = { Text("Leave After (minutes)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = {
                    configManager.resetAll()
                    threshold = ConfigManager.DEFAULT_THRESHOLD
                    interval = ConfigManager.DEFAULT_INTERVAL.toFloat()
                    jitterMin = ConfigManager.DEFAULT_JITTER_MIN.toString()
                    jitterMax = ConfigManager.DEFAULT_JITTER_MAX.toString()
                    autoLeaveEnabled = false
                    autoLeaveMinutes = ConfigManager.DEFAULT_AUTO_LEAVE_MINUTES.toString()
                    Toast.makeText(context, "Settings Reset", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333333)),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Reset", tint = Color.White)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Reset All Settings", color = Color.White)
            }
        }
    }

    @Composable
    fun LogScreen() {
        val context = LocalContext.current
        var logLines by remember { mutableStateOf(configManager.getLog()) }

        // Poll logs occasionally
        LaunchedEffect(Unit) {
            while (true) {
                logLines = configManager.getLog()
                kotlinx.coroutines.delay(1000)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Activity Log",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Row {
                    TextButton(onClick = {
                        configManager.clearLog()
                        logLines = emptyList()
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "Clear", tint = Color(0xFFE91E63))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Clear", color = Color(0xFFE91E63))
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    TextButton(onClick = {
                        val text = logLines.joinToString("\n")
                        val shareIntent = Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, text)
                            type = "text/plain"
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Export Donation Log"))
                    }) {
                        Icon(Icons.Default.Share, contentDescription = "Export", tint = Color(0xFFFFB300))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Export", color = Color(0xFFFFB300))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1E1E1E))
                    .padding(12.dp)
            ) {
                if (logLines.isEmpty()) {
                    Text(
                        text = "No log entries yet. Start the bot and donations will be logged here.",
                        color = Color.Gray,
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        reverseLayout = true // Show latest at the bottom
                    ) {
                        itemsIndexed(logLines.reversed()) { _, line ->
                            Text(
                                text = line,
                                color = if (line.contains("Error", true) || line.contains("Failed", true)) Color(0xFFF44336) else Color.LightGray,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
