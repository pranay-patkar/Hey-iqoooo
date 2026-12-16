package com.heyiq

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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

                    // Render in-app full-screen golden glow overlay if Try "Hey iQ" Now is tapped
                    // before system overlay permission or WakeForegroundService is active.
                    if (pillState.isAwakeBarVisible && !serviceOverlayAttached && !lockActivityShowing) {
                        WakeOverlayUi(
                            state = pillState,
                            visible = true,
                            onCapsuleTap = {
                                container.triggerLightHaptic()
                                container.startManualVoiceCapture()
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
