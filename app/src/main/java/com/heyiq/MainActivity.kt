package com.heyiq

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.heyiq.overlay.WakeOverlayUi
import com.heyiq.overlay.WakeScreenActivity
import com.heyiq.ui.dashboard.DashboardScreen
import com.heyiq.ui.dashboard.DashboardViewModel
import com.heyiq.ui.theme.CarbonBlack
import com.heyiq.ui.theme.HeyIqTheme
import com.heyiq.voice.WakeForegroundService
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as HeyIqApp).container

        setContent {
            HeyIqTheme {
                val pillState by container.agentOrchestrator.pillState.collectAsState()
                val serviceOverlayAttached by WakeForegroundService.isOverlayAttached.collectAsState()
                val lockActivityShowing by WakeScreenActivity.isShowing.collectAsState()

                var showInAppWakeOverlay by remember { mutableStateOf(false) }

                LaunchedEffect(pillState.isAwakeBarVisible, serviceOverlayAttached, lockActivityShowing) {
                    if (pillState.isAwakeBarVisible && !serviceOverlayAttached && !lockActivityShowing) {
                        showInAppWakeOverlay = true
                    } else if (!pillState.isAwakeBarVisible && showInAppWakeOverlay) {
                        delay(300L)
                        if (!container.agentOrchestrator.pillState.value.isAwakeBarVisible) {
                            showInAppWakeOverlay = false
                        }
                    } else if (serviceOverlayAttached || lockActivityShowing) {
                        showInAppWakeOverlay = false
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    Surface(
                        color = CarbonBlack,
                        modifier = Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                    ) {
                        val navController = rememberNavController()
                        NavHost(
                            navController = navController,
                            startDestination = "dashboard"
                        ) {
                            composable("dashboard") {
                                val dashboardViewModel: DashboardViewModel = viewModel(
                                    factory = DashboardViewModel.Factory(container)
                                )
                                DashboardScreen(viewModel = dashboardViewModel)
                            }
                            // TODO: Add dedicated routes for MacroLibraryScreen and SettingsScreen
                        }
                    }

                    // Render in-app full-screen liquid-gold glow overlay when Try "Hey iQ" Now
                    // is tapped before overlay permission or WakeForegroundService is active.
                    if (showInAppWakeOverlay) {
                        BackHandler(enabled = true) {
                            container.dismissWakeSession()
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
        }
    }
}
