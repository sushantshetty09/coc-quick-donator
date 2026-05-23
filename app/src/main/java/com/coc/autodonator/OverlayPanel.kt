package com.coc.autodonator

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.roundToInt

object OverlayPanel {

    private var composeView: ComposeView? = null
    private var windowManager: WindowManager? = null
    private val viewModelStore = ViewModelStore()

    @SuppressLint("ClickableViewAccessibility")
    fun show(service: LifecycleService) {
        if (composeView != null) return

        windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 100
            y = 300
        }

        composeView = ComposeView(service).apply {
            setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            
            // Set up Compose environment requirements in Service context
            setViewTreeLifecycleOwner(service)
            setViewTreeViewModelStoreOwner(object : ViewModelStoreOwner {
                override val viewModelStore = this@OverlayPanel.viewModelStore
            })
            
            val savedStateOwner = object : SavedStateRegistryOwner {
                private val controller = SavedStateRegistryController.create(this)
                init { controller.performRestore(null) }
                override val savedStateRegistry: SavedStateRegistry = controller.savedStateRegistry
                override val lifecycle = service.lifecycle
            }
            setViewTreeSavedStateRegistryOwner(savedStateOwner)

            setContent {
                MaterialTheme {
                    OverlayContent(
                        service = service as BotService,
                        onDrag = { dx, dy ->
                            params.x = (params.x + dx).roundToInt()
                            params.y = (params.y + dy).roundToInt()
                            windowManager?.updateViewLayout(this@apply, params)
                        }
                    )
                }
            }
        }

        try {
            windowManager?.addView(composeView, params)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun hide(context: Context) {
        composeView?.let {
            try {
                windowManager?.removeView(it)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            composeView = null
        }
    }
}

@Composable
fun OverlayContent(service: BotService, onDrag: (Float, Float) -> Unit) {
    var isExpanded by remember { mutableStateOf(false) }
    var donationCount by remember { mutableStateOf(0) }
    var elapsedTime by remember { mutableStateOf("0:00") }
    var botStatus by remember { mutableStateOf(BotService.STATUS_RUNNING) }

    // Periodically update state from the running BotService
    LaunchedEffect(Unit) {
        while (true) {
            donationCount = service.donationCount
            elapsedTime = service.formatElapsedTime()
            botStatus = service.botStatus
            kotlinx.coroutines.delay(500)
        }
    }

    Box(
        modifier = Modifier
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
    ) {
        if (!isExpanded) {
            // Collapsed Pill View
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xCC1E1E24))
                    .clickable { isExpanded = true }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when (botStatus) {
                                BotService.STATUS_RUNNING -> Color(0xFF4CAF50)
                                BotService.STATUS_PAUSED -> Color(0xFFFFC107)
                                else -> Color(0xFFF44336)
                            }
                        )
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "$donationCount",
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(end = 4.dp)
                )
                Text(
                    text = "|",
                    color = Color.Gray,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = elapsedTime,
                    color = Color.White,
                    fontSize = 12.sp
                )
            }
        } else {
            // Expanded Card View
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xF21C1B1F)),
                modifier = Modifier
                    .width(200.dp)
                    .padding(4.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "CoC Donator",
                            color = Color.White,
                            fontSize = 14.sp
                        )
                        IconButton(
                            onClick = { isExpanded = false },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Collapse",
                                tint = Color.Gray,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Divider(color = Color.DarkGray, modifier = Modifier.padding(vertical = 8.dp))

                    Text(
                        text = "Status: $botStatus",
                        color = when (botStatus) {
                            BotService.STATUS_RUNNING -> Color(0xFF4CAF50)
                            BotService.STATUS_PAUSED -> Color(0xFFFFC107)
                            else -> Color(0xFFF44336)
                        },
                        fontSize = 13.sp
                    )
                    Text(
                        text = "Donated: $donationCount",
                        color = Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Text(
                        text = "Time: $elapsedTime",
                        color = Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        if (botStatus == BotService.STATUS_RUNNING) {
                            IconButton(onClick = { service.pauseBot() }) {
                                Icon(Icons.Default.Pause, contentDescription = "Pause", tint = Color.White)
                            }
                        } else if (botStatus == BotService.STATUS_PAUSED) {
                            IconButton(onClick = { service.resumeBot() }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Resume", tint = Color.White)
                            }
                        }
                        IconButton(onClick = { service.stopBot() }) {
                            Icon(Icons.Default.Stop, contentDescription = "Stop", tint = Color(0xFFE91E63))
                        }
                        IconButton(onClick = {
                            val intent = Intent(service, MainActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            service.startActivity(intent)
                        }) {
                            Icon(Icons.Default.Settings, contentDescription = "Open Settings", tint = Color.White)
                        }
                    }
                }
            }
        }
    }
}
