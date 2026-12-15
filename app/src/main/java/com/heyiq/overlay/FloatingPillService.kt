package com.heyiq.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.heyiq.HeyIqApp
import com.heyiq.MainActivity
import com.heyiq.R
import com.heyiq.ui.theme.HeyIqTheme
import com.heyiq.voice.VoiceTranscriptEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * ForegroundService hosting a draggable Jetpack Compose Floating Pill inside WindowManager.
 * Properly wires LifecycleOwner, SavedStateRegistryOwner, and ViewModelStoreOwner so
 * Compose renders safely over full-screen apps and games without crashing.
 */
class FloatingPillService :
    LifecycleService(),
    SavedStateRegistryOwner,
    ViewModelStoreOwner {

    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    private val internalViewModelStore = ViewModelStore()
    override val viewModelStore: ViewModelStore
        get() = internalViewModelStore

    private lateinit var windowManager: WindowManager
    private var overlayView: ComposeView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isExpanded by mutableStateOf(false)

    override fun onCreate() {
        savedStateRegistryController.performAttach()
        savedStateRegistryController.performRestore(null)
        super.onCreate()

        startForegroundSafely()

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val container = (application as HeyIqApp).container

        lifecycleScope.launch {
            container.voiceCommandManager.events.collect { event ->
                when (event) {
                    is VoiceTranscriptEvent.Partial ->
                        container.agentOrchestrator.setListening(true, event.text)
                    is VoiceTranscriptEvent.Final -> {
                        container.agentOrchestrator.setListening(false)
                        container.agentOrchestrator.handleCommand(event.text)
                    }
                    is VoiceTranscriptEvent.Error ->
                        container.agentOrchestrator.setListening(false)
                }
            }
        }

        attachOverlayView(container)
        _isRunning.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        overlayView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        overlayView = null
        internalViewModelStore.clear()
        super.onDestroy()
    }

    private fun attachOverlayView(container: com.heyiq.AppContainer) {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 48
            y = 140
        }
        layoutParams = params

        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@FloatingPillService)
            setViewTreeSavedStateRegistryOwner(this@FloatingPillService)
            setViewTreeViewModelStoreOwner(this@FloatingPillService)

            setContent {
                HeyIqTheme {
                    val pillState by container.agentOrchestrator.pillState.collectAsState()
                    FloatingPillUi(
                        state = pillState,
                        expanded = isExpanded,
                        onToggleExpand = { toggleExpandedState() },
                        onDrag = { dx, dy -> updateOverlayPosition(dx, dy) },
                        onVoiceTap = {
                            container.agentOrchestrator.setListening(true)
                            container.voiceCommandManager.startListening()
                        },
                        onQuickCommand = { cmd ->
                            lifecycleScope.launch {
                                container.agentOrchestrator.handleCommand(cmd)
                            }
                        },
                        onDismissService = { stopSelf() }
                    )
                }
            }
        }

        overlayView = composeView
        windowManager.addView(composeView, params)
    }

    private fun toggleExpandedState() {
        isExpanded = !isExpanded
        val params = layoutParams ?: return
        val view = overlayView ?: return
        params.flags = if (isExpanded) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun updateOverlayPosition(dx: Float, dy: Float) {
        val params = layoutParams ?: return
        val view = overlayView ?: return
        params.x += dx.roundToInt()
        params.y += dy.roundToInt()
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun startForegroundSafely() {
        createNotificationChannel()
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.pill_notification_title))
            .setContentText(getString(R.string.pill_notification_body))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.pill_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "hey_iq_floating_pill"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_STOP = "com.heyiq.action.STOP_PILL"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FloatingPillService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingPillService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
