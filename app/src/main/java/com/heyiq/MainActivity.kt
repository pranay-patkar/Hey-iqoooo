package com.heyiq

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.heyiq.ui.dashboard.DashboardScreen
import com.heyiq.ui.dashboard.DashboardViewModel
import com.heyiq.ui.theme.CarbonBlack
import com.heyiq.ui.theme.HeyIqTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as HeyIqApp).container

        setContent {
            HeyIqTheme {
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
            }
        }
    }
}
