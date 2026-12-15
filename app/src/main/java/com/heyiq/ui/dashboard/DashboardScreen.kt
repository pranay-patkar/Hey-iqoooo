package com.heyiq.ui.dashboard

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heyiq.camera.CameraIntelligenceActivity
import com.heyiq.hardware.ThermalSnapshot
import com.heyiq.storage.ActionLogEntity
import com.heyiq.ui.permissions.PermissionHelper
import com.heyiq.ui.permissions.PermissionStatusSnapshot
import com.heyiq.ui.theme.AlertRed
import com.heyiq.ui.theme.CarbonBlack
import com.heyiq.ui.theme.CrispWhite
import com.heyiq.ui.theme.DarkCard
import com.heyiq.ui.theme.DividerHairline
import com.heyiq.ui.theme.IqooYellow
import com.heyiq.ui.theme.MutedGray
import com.heyiq.ui.theme.NominalGreen

private val QUICK_LOCAL_COMMANDS = listOf(
    "turn on DND",
    "set volume to 50%",
    "open Wi-Fi settings",
    "set alarm for 7 AM",
    "check battery temperature"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val thermal by viewModel.thermalState.collectAsStateWithLifecycle()
    val pillState by viewModel.pillState.collectAsStateWithLifecycle()
    val isPillRunning by viewModel.isPillRunning.collectAsStateWithLifecycle()
    val isListening by viewModel.isListening.collectAsStateWithLifecycle()
    val consoleInput by viewModel.consoleInput.collectAsStateWithLifecycle()
    val logs by viewModel.actionLogs.collectAsStateWithLifecycle()

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.refreshPermissions(context)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(CarbonBlack)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "HEY iQ",
                        style = MaterialTheme.typography.headlineMedium,
                        color = IqooYellow
                    )
                    Text(
                        text = "On-Device OS Agent · iQOO Performance Edition",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedGray
                    )
                }
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(context, CameraIntelligenceActivity::class.java))
                    },
                    border = BorderStroke(1.dp, IqooYellow.copy(alpha = 0.65f))
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = "Vision Scan",
                        tint = IqooYellow,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Scan", color = CrispWhite)
                }
            }
        }

        // Floating Pill Toggle Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCard),
                border = BorderStroke(1.dp, DividerHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Floating Pill Overlay",
                            style = MaterialTheme.typography.titleMedium,
                            color = CrispWhite
                        )
                        Text(
                            text = "${pillState.headline} · ${pillState.detail}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedGray
                        )
                    }
                    Switch(
                        checked = isPillRunning,
                        onCheckedChange = { viewModel.toggleFloatingPill(context) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = CarbonBlack,
                            checkedTrackColor = IqooYellow
                        )
                    )
                }
            }
        }

        // Live Thermal Guard Card
        item {
            ThermalGuardCard(
                thermal = thermal,
                onSimulate43C = { viewModel.simulateThermalAlert43C() },
                onResetSensor = { viewModel.clearThermalSimulation() }
            )
        }

        // Quick Test Console
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DarkCard),
                border = BorderStroke(1.dp, DividerHairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Quick Test Console",
                        style = MaterialTheme.typography.titleMedium,
                        color = CrispWhite
                    )
                    Text(
                        text = "Test offline local routing (<200ms) or multi-step cloud escalation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedGray
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = consoleInput,
                            onValueChange = viewModel::onConsoleInputChanged,
                            placeholder = { Text("Try: set volume to 50%", color = MutedGray) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = IqooYellow,
                                unfocusedBorderColor = DividerHairline,
                                focusedTextColor = CrispWhite,
                                unfocusedTextColor = CrispWhite,
                                cursorColor = IqooYellow
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (permissions.microphoneGranted) {
                                    viewModel.toggleVoiceInput()
                                } else {
                                    runtimePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            modifier = Modifier
                                .background(
                                    color = if (isListening) IqooYellow else CarbonBlack,
                                    shape = RoundedCornerShape(10.dp)
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = "Speak Command",
                                tint = if (isListening) CarbonBlack else IqooYellow
                            )
                        }
                        IconButton(
                            onClick = { viewModel.submitCommand() },
                            modifier = Modifier.background(
                                color = IqooYellow,
                                shape = RoundedCornerShape(10.dp)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Send,
                                contentDescription = "Send Command",
                                tint = CarbonBlack
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QUICK_LOCAL_COMMANDS.forEach { preset ->
                            OutlinedButton(
                                onClick = {
                                    viewModel.onConsoleInputChanged(preset)
                                    viewModel.submitCommand(preset)
                                },
                                border = BorderStroke(1.dp, DividerHairline)
                            ) {
                                Text(
                                    text = preset,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CrispWhite
                                )
                            }
                        }
                    }
                }
            }
        }

        // Permission Checklist Card
        item {
            PermissionChecklistCard(
                status = permissions,
                onRequestOverlay = { PermissionHelper.launchOverlaySettings(context) },
                onRequestAccessibility = { PermissionHelper.launchAccessibilitySettings(context) },
                onRequestMic = { runtimePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                onRequestCamera = { runtimePermissionLauncher.launch(Manifest.permission.CAMERA) },
                onRequestDnd = { PermissionHelper.launchDndAccessSettings(context) },
                onRequestNotifications = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        runtimePermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        PermissionHelper.launchNotificationSettings(context)
                    }
                }
            )
        }

        // Agent Logs Section Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Agent Execution Logs",
                    style = MaterialTheme.typography.titleMedium,
                    color = CrispWhite
                )
                if (logs.isNotEmpty()) {
                    TextButton(onClick = { viewModel.clearLogs() }) {
                        Text("Clear", color = IqooYellow)
                    }
                }
            }
        }

        if (logs.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DarkCard),
                    border = BorderStroke(1.dp, DividerHairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No commands executed yet. Tap any preset above to verify offline fast-path routing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedGray,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(logs, key = { it.id }) { log ->
                ActionLogRow(log = log)
            }
        }
    }
}

@Composable
private fun ThermalGuardCard(
    thermal: ThermalSnapshot,
    onSimulate43C: () -> Unit,
    onResetSensor: () -> Unit
) {
    val border = if (thermal.isAlertTriggered) IqooYellow else DividerHairline

    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = BorderStroke(if (thermal.isAlertTriggered) 1.5.dp else 1.dp, border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (thermal.isAlertTriggered) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Thermal Warning",
                            tint = IqooYellow,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = "Live Thermal Watchdog",
                        style = MaterialTheme.typography.titleMedium,
                        color = CrispWhite
                    )
                }
                Text(
                    text = "${String.format(java.util.Locale.US, "%.1f", thermal.temperatureCelsius)}°C",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = if (thermal.isAlertTriggered) IqooYellow else NominalGreen
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Battery ${thermal.batteryLevelPercent}% · ${if (thermal.isCharging) "Charging" else "Unplugged"} · Threshold ${thermal.thresholdCelsius}°C",
                style = MaterialTheme.typography.labelMedium,
                color = MutedGray
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = thermal.recommendedAction,
                style = MaterialTheme.typography.bodyMedium,
                color = if (thermal.isAlertTriggered) IqooYellow else CrispWhite
            )

            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onSimulate43C,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = IqooYellow,
                        contentColor = CarbonBlack
                    )
                ) {
                    Text("Simulate 43°C Alert")
                }
                if (thermal.isSimulatedOverride) {
                    OutlinedButton(onClick = onResetSensor) {
                        Text("Live Sensor", color = CrispWhite)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionChecklistCard(
    status: PermissionStatusSnapshot,
    onRequestOverlay: () -> Unit,
    onRequestAccessibility: () -> Unit,
    onRequestMic: () -> Unit,
    onRequestCamera: () -> Unit,
    onRequestDnd: () -> Unit,
    onRequestNotifications: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = BorderStroke(1.dp, DividerHairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Device Permissions Checklist",
                style = MaterialTheme.typography.titleMedium,
                color = CrispWhite
            )
            Spacer(modifier = Modifier.height(8.dp))

            PermissionItemRow("Display Over Other Apps", status.overlayGranted, onRequestOverlay)
            HorizontalDivider(color = DividerHairline)
            PermissionItemRow("Hey iQ Accessibility Engine", status.accessibilityGranted, onRequestAccessibility)
            HorizontalDivider(color = DividerHairline)
            PermissionItemRow("Microphone (Voice Commands)", status.microphoneGranted, onRequestMic)
            HorizontalDivider(color = DividerHairline)
            PermissionItemRow("Camera (Vision Scanner)", status.cameraGranted, onRequestCamera)
            HorizontalDivider(color = DividerHairline)
            PermissionItemRow("Do Not Disturb Policy Access", status.dndAccessGranted, onRequestDnd)
            HorizontalDivider(color = DividerHairline)
            PermissionItemRow("Foreground Service Notifications", status.notificationsGranted, onRequestNotifications)
        }
    }
}

@Composable
private fun PermissionItemRow(
    title: String,
    granted: Boolean,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = CrispWhite,
            modifier = Modifier.weight(1f)
        )
        if (granted) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Granted",
                    tint = NominalGreen,
                    modifier = Modifier.size(16.dp)
                )
                Text("Granted", style = MaterialTheme.typography.labelMedium, color = NominalGreen)
            }
        } else {
            TextButton(onClick = onAction) {
                Text("Enable", color = IqooYellow, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun ActionLogRow(log: ActionLogEntity) {
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = BorderStroke(1.dp, DividerHairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = log.route,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (log.success) IqooYellow else AlertRed
                )
                Text(
                    text = "${log.latencyMs}ms",
                    style = MaterialTheme.typography.labelMedium,
                    color = MutedGray
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = log.command,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = CrispWhite
            )
            Text(
                text = log.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MutedGray
            )
        }
    }
}
