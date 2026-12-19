package com.heyiq.voice

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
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
import com.heyiq.AppContainer
import com.heyiq.HeyIqApp
import com.heyiq.MainActivity
import com.heyiq.R
import com.heyiq.overlay.WakeOverlayUi
import com.heyiq.overlay.WakeScreenActivity
import com.heyiq.ui.theme.HeyIqTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Always-on background ForegroundService (microphone | specialUse) keeping silent Vosk
 * wake listening alive when the screen is ON or OFF, with ZERO idle floating pixels.
 * Only attaches the full-screen WindowManager golden-glow overlay while actively triggered.
 */
class WakeForegroundService :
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
    private lateinit var powerManager: PowerManager
    private lateinit var keyguardManager: KeyguardManager

    private var overlayView: View? = null
    private var detachJob: Job? = null

    override fun onCreate() {
        savedStateRegistryController.performAttach()
        savedStateRegistryController.performRestore(null)
        super.onCreate()

        startForegroundSafely()

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

        val container = (application as HeyIqApp).container

        lifecycleScope.launch {
            container.agentOrchestrator.pillState.collect { state ->
                if (state.isAwakeBarVisible) {
                    detachJob?.cancel()
                    val lockedOrOff = !powerManager.isInteractive || keyguardManager.isKeyguardLocked
                    if (!lockedOrOff && !WakeScreenActivity.isShowing.value && Settings.canDrawOverlays(this@WakeForegroundService)) {
                        attachWakeOverlayIfNeeded(container)
                    }
                } else {
                    scheduleDetachOverlay()
                }
            }
        }

        activeServiceRef = WeakReference(this)
        _isRunning.value = true
        ensureWakeListeningIfEnabled(container)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val container = (application as HeyIqApp).container

        if (intent?.action == ACTION_STOP) {
            container.wakeWordEngine.stop()
            removeOverlayImmediately()
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundSafely()
        ensureWakeListeningIfEnabled(container)
        return START_STICKY
    }

    override fun onDestroy() {
        if (activeServiceRef?.get() === this) {
            activeServiceRef = null
        }
        _isRunning.value = false
        detachJob?.cancel()
        removeOverlayImmediately()
        val container = (application as HeyIqApp).container
        container.wakeWordEngine.stop()
        internalViewModelStore.clear()
        super.onDestroy()
    }

    private fun ensureWakeListeningIfEnabled(container: AppContainer) {
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (hasMic && container.voiceWakePreferences.isEnabled()) {
            container.wakeWordEngine.start()
        }
    }

    private fun attachWakeOverlayIfNeeded(container: AppContainer) {
        if (overlayView != null) return
        if (!Settings.canDrawOverlays(this)) return

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@WakeForegroundService)
            setViewTreeSavedStateRegistryOwner(this@WakeForegroundService)
            setViewTreeViewModelStoreOwner(this@WakeForegroundService)

            setContent {
                HeyIqTheme {
                    val pillState by container.agentOrchestrator.pillState.collectAsState()
                    WakeOverlayUi(
                        state = pillState,
                        visible = pillState.isAwakeBarVisible,
                        onMicTap = {
                            container.triggerLightHaptic()
                            container.startManualVoiceCapture()
                        },
                        onKeyboardTap = {
                            container.triggerLightHaptic()
                            container.enterTypingMode()
                        },
                        onSubmitText = { typed ->
                            container.triggerLightHaptic()
                            container.submitTypedOverlayCommand(typed)
                        },
                        onDismiss = {
                            container.dismissWakeSession()
                        }
                    )
                }
            }
        }

        val rootContainer = object : FrameLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) {
                        container.dismissWakeSession()
                    }
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            isFocusable = true
            isFocusableInTouchMode = true
            setViewTreeLifecycleOwner(this@WakeForegroundService)
            setViewTreeSavedStateRegistryOwner(this@WakeForegroundService)
            setViewTreeViewModelStoreOwner(this@WakeForegroundService)
            addView(
                composeView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        runCatching {
            windowManager.addView(rootContainer, params)
            rootContainer.requestFocus()
            overlayView = rootContainer
            _isOverlayAttached.value = true
        }
    }

    private fun scheduleDetachOverlay() {
        if (overlayView == null) return
        val container = (application as HeyIqApp).container
        detachJob?.cancel()
        detachJob = lifecycleScope.launch {
            delay(300L)
            if (!container.agentOrchestrator.pillState.value.isAwakeBarVisible) {
                removeOverlayImmediately()
            }
        }
    }

    private fun removeOverlayImmediately() {
        overlayView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        overlayView = null
        _isOverlayAttached.value = false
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

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fgsTypes = if (hasMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIFICATION_ID, notification, fgsTypes)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasMic) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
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
        private const val CHANNEL_ID = "hey_iq_wake_service"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_STOP = "com.heyiq.action.STOP_WAKE_SERVICE"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _isOverlayAttached = MutableStateFlow(false)
        val isOverlayAttached: StateFlow<Boolean> = _isOverlayAttached.asStateFlow()

        @Volatile
        private var activeServiceRef: WeakReference<WakeForegroundService>? = null

        val activeInstance: WakeForegroundService?
            get() = activeServiceRef?.get()

        fun start(context: Context) {
            val intent = Intent(context, WakeForegroundService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, WakeForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
