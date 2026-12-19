package com.heyiq.overlay

import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.app.NotificationCompat
import androidx.core.view.WindowCompat
import com.heyiq.HeyIqApp
import com.heyiq.R
import com.heyiq.ui.theme.HeyIqTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/**
 * Transparent full-screen Activity shown over the lockscreen when "Hey iQ" is spoken
 * while the screen is OFF or locked, ensuring Android 14+ lights up the display and can
 * cleanly dismiss non-secure (Swipe/None) or secure keyguards when launching apps.
 */
class WakeScreenActivity : ComponentActivity() {

    private val keyguardManager: KeyguardManager
        get() = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        activeActivityRef = WeakReference(this)
        _isShowing.value = true
        cancelFullScreenNotification(this)

        // If the screen uses Swipe / None lock, smoothly dismiss the keyguard right away.
        if (keyguardManager.isKeyguardLocked && !keyguardManager.isDeviceSecure) {
            runCatching {
                keyguardManager.requestDismissKeyguard(this, null)
            }
        }

        val container = (application as HeyIqApp).container

        setContent {
            HeyIqTheme {
                val pillState by container.agentOrchestrator.pillState.collectAsState()

                BackHandler(enabled = true) {
                    container.dismissWakeSession()
                }

                LaunchedEffect(pillState.isAwakeBarVisible) {
                    if (!pillState.isAwakeBarVisible) {
                        delay(300L)
                        if (!container.agentOrchestrator.pillState.value.isAwakeBarVisible) {
                            finishAndSuppressAnimation()
                        }
                    }
                }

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

    override fun onResume() {
        super.onResume()
        activeActivityRef = WeakReference(this)
        cancelFullScreenNotification(this)
    }

    override fun onDestroy() {
        if (activeActivityRef?.get() === this) {
            activeActivityRef = null
        }
        _isShowing.value = false
        super.onDestroy()
    }

    /**
     * Requests keyguard dismissal before launching an app or settings panel when locked.
     */
    fun runAfterUnlock(onUnlocked: () -> Unit) {
        if (!keyguardManager.isKeyguardLocked) {
            onUnlocked()
            return
        }
        runCatching {
            keyguardManager.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        Log.d(LOG_TAG, "Keyguard dismissed — executing deferred launch")
                        onUnlocked()
                    }

                    override fun onDismissCancelled() {
                        Log.d(LOG_TAG, "Keyguard dismiss cancelled by user")
                    }

                    override fun onDismissError() {
                        Log.w(LOG_TAG, "Keyguard dismiss error — attempting launch anyway")
                        onUnlocked()
                    }
                }
            )
        }.onFailure { err ->
            Log.w(LOG_TAG, "requestDismissKeyguard failed", err)
            onUnlocked()
        }
    }

    @Suppress("DEPRECATION")
    private fun finishAndSuppressAnimation() {
        finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val LOG_TAG = "HeyIQ_Wake"
        private const val FULL_SCREEN_CHANNEL_ID = "hey_iq_lockscreen_wake"
        private const val FULL_SCREEN_NOTIFICATION_ID = 4102

        private val _isShowing = MutableStateFlow(false)
        val isShowing: StateFlow<Boolean> = _isShowing.asStateFlow()

        @Volatile
        private var activeActivityRef: WeakReference<WakeScreenActivity>? = null

        val activeInstance: WakeScreenActivity?
            get() = activeActivityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

        fun launch(context: Context) {
            val intent = Intent(context, WakeScreenActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
            }
            val startedDirectly = runCatching {
                context.startActivity(intent)
                true
            }.getOrElse { err ->
                Log.w(LOG_TAG, "Direct WakeScreenActivity launch blocked, using full-screen intent", err)
                false
            }
            if (!startedDirectly) {
                postFullScreenWakeNotification(context, intent)
            }
        }

        fun postFullScreenWakeNotification(context: Context, intent: Intent? = null) {
            val targetIntent = intent ?: Intent(context, WakeScreenActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
            }
            runCatching {
                val manager = context.getSystemService(NotificationManager::class.java)
                val channel = NotificationChannel(
                    FULL_SCREEN_CHANNEL_ID,
                    "Hey iQ Screen Wake",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Wakes the screen when you say Hey iQ"
                    setSound(null, null)
                    enableVibration(false)
                }
                manager.createNotificationChannel(channel)

                val pendingIntent = PendingIntent.getActivity(
                    context,
                    FULL_SCREEN_NOTIFICATION_ID,
                    targetIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val notification = NotificationCompat.Builder(context, FULL_SCREEN_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .setContentTitle(context.getString(R.string.app_name))
                    .setContentText("Listening...")
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setFullScreenIntent(pendingIntent, true)
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .setTimeoutAfter(8_000L)
                    .build()

                manager.notify(FULL_SCREEN_NOTIFICATION_ID, notification)
            }.onFailure { err ->
                Log.w(LOG_TAG, "Failed posting full-screen wake notification", err)
            }
        }

        fun cancelFullScreenNotification(context: Context) {
            runCatching {
                val manager = context.getSystemService(NotificationManager::class.java)
                manager.cancel(FULL_SCREEN_NOTIFICATION_ID)
            }
        }
    }
}
