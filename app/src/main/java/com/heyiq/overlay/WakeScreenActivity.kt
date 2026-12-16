package com.heyiq.overlay

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import com.heyiq.HeyIqApp
import com.heyiq.ui.theme.HeyIqTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Transparent full-screen Activity shown over the lockscreen when "Hey iQ" is spoken
 * while the screen is OFF or locked, ensuring Samsung One UI / Android 14+ lights up the display.
 */
class WakeScreenActivity : ComponentActivity() {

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

        _isShowing.value = true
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

    override fun onDestroy() {
        _isShowing.value = false
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun finishAndSuppressAnimation() {
        finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        private val _isShowing = MutableStateFlow(false)
        val isShowing: StateFlow<Boolean> = _isShowing.asStateFlow()

        fun launch(context: Context) {
            val intent = Intent(context, WakeScreenActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
            }
            context.startActivity(intent)
        }
    }
}
