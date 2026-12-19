package com.heyiq.ui.dashboard

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.heyiq.agent.PillVisualMode
import com.heyiq.ai.ModelState
import com.heyiq.camera.CameraIntelligenceActivity
import com.heyiq.hardware.ThermalSnapshot
import com.heyiq.storage.ActionLogEntity
import com.heyiq.ui.permissions.PermissionHelper
import com.heyiq.ui.permissions.PermissionStatusSnapshot
import com.heyiq.ui.theme.CarbonBlack
import com.heyiq.ui.theme.CrispWhite
import com.heyiq.ui.theme.DarkCard
import com.heyiq.ui.theme.ElevatedDarkCard
import com.heyiq.ui.theme.HairlineBorder
import com.heyiq.ui.theme.IqLogoMark
import com.heyiq.ui.theme.IqooYellow
import com.heyiq.ui.theme.MutedGray
import com.heyiq.ui.theme.NominalGreen
import com.heyiq.ui.theme.WarmAmber
import java.util.Locale

private data class QuickChip(
    val label: String,
    val command: String
)

private val QUICK_ACTION_CHIPS = listOf(
    QuickChip("Do Not Disturb", "turn on DND"),
    QuickChip("Volume 50%", "set volume to 50%"),
    QuickChip("Wi-Fi", "open Wi-Fi settings"),
    QuickChip("7 AM Alarm", "set alarm for 7 AM"),
    QuickChip("Check Temp", "check battery temperature")
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val thermal by viewModel.thermalState.collectAsStateWithLifecycle()
    val pillState by viewModel.pillState.collectAsStateWithLifecycle()
    val isVoiceWakePreferred by viewModel.isVoiceWakePreferred.collectAsStateWithLifecycle()
    val isVoiceWakeActive by viewModel.isVoiceWakeActive.collectAsStateWithLifecycle()
    val wakeStatusText by viewModel.wakeStatusText.collectAsStateWithLifecycle()
    val modelState by viewModel.modelState.collectAsStateWithLifecycle()
    val isRecognizerListening by viewModel.isListening.collectAsStateWithLifecycle()
    val isListening = isRecognizerListening || pillState.mode == PillVisualMode.LISTENING
    val consoleInput by viewModel.consoleInput.collectAsStateWithLifecycle()
    val logs by viewModel.actionLogs.collectAsStateWithLifecycle()

    var showSetupSheet by remember { mutableStateOf(false) }
    var pendingEnableVoiceWake by remember { mutableStateOf(false) }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshPermissions(context)
        if (granted && pendingEnableVoiceWake) {
            pendingEnableVoiceWake = false
            viewModel.toggleVoiceWake(context)
        } else {
            pendingEnableVoiceWake = false
        }
        viewModel.ensureAlwaysOnActive(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions(context)
                viewModel.ensureAlwaysOnActive(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.refreshPermissions(context)
        viewModel.ensureAlwaysOnActive(context)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val allCorePermissionsGranted = permissions.overlayGranted &&
        permissions.accessibilityGranted &&
        permissions.microphoneGranted &&
        permissions.cameraGranted &&
        permissions.dndAccessGranted &&
        permissions.notificationsGranted

    Scaffold(
        containerColor = CarbonBlack,
        bottomBar = {
            FloatingCommandBar(
                input = consoleInput,
                isListening = isListening,
                onInputChange = viewModel::onConsoleInputChanged,
                onQuickChipClick = { chip -> viewModel.submitCommand(chip.command) },
                onMicClick = {
                    if (permissions.microphoneGranted) {
                        viewModel.toggleVoiceInput()
                    } else {
                        runtimePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onSendClick = { viewModel.submitCommand() }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 14.dp,
                bottom = innerPadding.calculateBottomPadding() + 18.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .background(CarbonBlack)
        ) {
            // Minimal Top Header with official Hey iQ logo
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        IqLogoMark(
                            size = 44.dp,
                            glowing = isVoiceWakeActive || isListening
                        )
                        Column {
                            Text(
                                text = "Hey iQ",
                                style = MaterialTheme.typography.headlineMedium,
                                color = CrispWhite
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val activeListening = isListening || isVoiceWakeActive
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (activeListening) IqooYellow else NominalGreen)
                                )
                                val headerSubtitle = when (val m = modelState) {
                                    is ModelState.Ready -> if (activeListening) {
                                        "Listening · ${m.modelName}"
                                    } else {
                                        "Ready · ${m.modelName}"
                                    }
                                    is ModelState.Downloading -> "Downloading AI (${(m.progress * 100).toInt()}%)"
                                    is ModelState.Loading -> "Loading local AI..."
                                    is ModelState.Error -> "Local AI needs attention"
                                    ModelState.NotDownloaded -> "Local AI · Not downloaded"
                                }
                                Text(
                                    text = headerSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MutedGray
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(
                            onClick = {
                                context.startActivity(
                                    Intent(context, CameraIntelligenceActivity::class.java)
                                )
                            },
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(DarkCard)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = "Scan with camera",
                                tint = CrispWhite,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        IconButton(
                            onClick = { showSetupSheet = true },
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(DarkCard)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Permissions and setup",
                                tint = if (allCorePermissionsGranted) CrispWhite else IqooYellow,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }

            // Compact Finish Setup Banner (only shown if any permission is missing)
            if (!allCorePermissionsGranted) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = DarkCard,
                        border = BorderStroke(1.dp, IqooYellow.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Finish setup",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = CrispWhite
                                )
                                Text(
                                    text = "Allow access so Hey iQ can wake over any app",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MutedGray
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Button(
                                onClick = { showSetupSheet = true },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = IqooYellow,
                                    contentColor = CarbonBlack
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "Set up",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Master One-Time "Hey iQ" Voice Wake Toggle Card + Live Model/Listener Status
            item {
                VoiceWakeMasterCard(
                    checked = isVoiceWakePreferred,
                    isActive = isVoiceWakeActive,
                    statusLine = wakeStatusText,
                    onCheckedChange = {
                        if (!isVoiceWakePreferred && !permissions.microphoneGranted) {
                            pendingEnableVoiceWake = true
                            runtimePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            viewModel.toggleVoiceWake(context)
                        }
                    }
                )
            }

            // Sleek On-Device Qwen 2.5 0.5B Model Downloader & Status Card
            item {
                OnDeviceAiModelCard(
                    modelState = modelState,
                    onDownloadClick = { viewModel.downloadLocalModel() },
                    onCancelClick = { viewModel.cancelLocalModelDownload() },
                    onReloadClick = { viewModel.reloadLocalModel() }
                )
            }

            // Clean yellow Try "Hey iQ" Now button
            item {
                Button(
                    onClick = { viewModel.triggerTestWake() },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = IqooYellow,
                        contentColor = CarbonBlack
                    ),
                    contentPadding = PaddingValues(vertical = 15.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Try \"Hey iQ\" Now",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }

            // Compact Phone Health Card
            item {
                PhoneHealthCard(
                    thermal = thermal,
                    onTestHeatAlert = { viewModel.simulateThermalAlert43C() },
                    onReset = { viewModel.clearThermalSimulation() }
                )
            }

            // Recent Activity Section Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent",
                        style = MaterialTheme.typography.titleMedium,
                        color = CrispWhite
                    )
                    if (logs.isNotEmpty()) {
                        TextButton(onClick = { viewModel.clearLogs() }) {
                            Text("Clear", color = MutedGray)
                        }
                    }
                }
            }

            if (logs.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = DarkCard,
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Ask anything below or say \"Hey iQ\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedGray,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            } else {
                items(logs, key = { it.id }) { log ->
                    RecentReplyItem(log = log)
                }
            }
        }
    }

    if (showSetupSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSetupSheet = false },
            sheetState = sheetState,
            containerColor = DarkCard,
            contentColor = CrispWhite
        ) {
            PermissionsSheetContent(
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
                },
                onRequestBatteryOpt = { PermissionHelper.launchIgnoreBatteryOptimizations(context) }
            )
        }
    }
}

@Composable
private fun VoiceWakeMasterCard(
    checked: Boolean,
    isActive: Boolean,
    statusLine: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = DarkCard,
        border = BorderStroke(
            width = 1.dp,
            color = if (checked && isActive) IqooYellow.copy(alpha = 0.45f) else HairlineBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "\"Hey iQ\" Voice Wake",
                        style = MaterialTheme.typography.titleMedium,
                        color = CrispWhite
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Turn on once — works even when screen is off",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedGray
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = CarbonBlack,
                        checkedTrackColor = IqooYellow,
                        uncheckedThumbColor = CrispWhite,
                        uncheckedTrackColor = ElevatedDarkCard,
                        uncheckedBorderColor = HairlineBorder
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                val dotColor = when {
                    statusLine.contains("Listening silently", ignoreCase = true) -> NominalGreen
                    checked -> IqooYellow
                    else -> MutedGray
                }
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = statusLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (checked) CrispWhite.copy(alpha = 0.88f) else MutedGray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun OnDeviceAiModelCard(
    modelState: ModelState,
    onDownloadClick: () -> Unit,
    onCancelClick: () -> Unit,
    onReloadClick: () -> Unit
) {
    val isReady = modelState is ModelState.Ready
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = DarkCard,
        border = BorderStroke(
            width = 1.dp,
            color = if (isReady) NominalGreen.copy(alpha = 0.35f) else HairlineBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "On-Device AI Model",
                        style = MaterialTheme.typography.titleMedium,
                        color = CrispWhite
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Qwen 2.5 0.5B · Offline",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedGray
                    )
                }

                if (modelState !is ModelState.Downloading) {
                    IconButton(
                        onClick = onReloadClick,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(ElevatedDarkCard)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Reload local model",
                            tint = MutedGray,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (modelState) {
                ModelState.NotDownloaded -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Not installed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedGray
                        )
                        Button(
                            onClick = onDownloadClick,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = IqooYellow,
                                contentColor = CarbonBlack
                            ),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "Download (~547 MB)",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }
                }

                is ModelState.Downloading -> {
                    val pct = (modelState.progress * 100f).toInt().coerceIn(0, 100)
                    LinearProgressIndicator(
                        progress = { modelState.progress.coerceIn(0f, 1f) },
                        color = IqooYellow,
                        trackColor = ElevatedDarkCard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Downloading ${modelState.mbDownloaded} / ${modelState.totalMb} MB ($pct%)",
                            style = MaterialTheme.typography.bodySmall,
                            color = CrispWhite.copy(alpha = 0.88f)
                        )
                        TextButton(onClick = onCancelClick) {
                            Text("Cancel", color = MutedGray)
                        }
                    }
                }

                ModelState.Loading -> {
                    LinearProgressIndicator(
                        color = IqooYellow,
                        trackColor = ElevatedDarkCard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Loading model into memory...",
                        style = MaterialTheme.typography.bodySmall,
                        color = IqooYellow
                    )
                }

                is ModelState.Ready -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(NominalGreen)
                        )
                        Text(
                            text = "Ready on device",
                            style = MaterialTheme.typography.bodySmall,
                            color = NominalGreen
                        )
                    }
                }

                is ModelState.Error -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = modelState.msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = WarmAmber,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Button(
                            onClick = onDownloadClick,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = IqooYellow,
                                contentColor = CarbonBlack
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Retry",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneHealthCard(
    thermal: ThermalSnapshot,
    onTestHeatAlert: () -> Unit,
    onReset: () -> Unit
) {
    val tempInt = String.format(Locale.US, "%.0f", thermal.temperatureCelsius)
    val healthLabel = if (thermal.isAlertTriggered) "Getting warm" else "Cool"
    val healthColor = if (thermal.isAlertTriggered) WarmAmber else NominalGreen
    val batteryLine = if (thermal.isCharging) {
        "Battery ${thermal.batteryLevelPercent}% · Charging"
    } else {
        "Battery ${thermal.batteryLevelPercent}%"
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = DarkCard,
        border = BorderStroke(
            width = 1.dp,
            color = if (thermal.isAlertTriggered) IqooYellow.copy(alpha = 0.65f) else HairlineBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Phone Health",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedGray
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "$tempInt°C · $healthLabel",
                    style = MaterialTheme.typography.titleLarge,
                    color = healthColor
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = batteryLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedGray
                )
            }

            if (thermal.isSimulatedOverride) {
                TextButton(onClick = onReset) {
                    Text("Reset", color = IqooYellow)
                }
            } else {
                TextButton(onClick = onTestHeatAlert) {
                    Text("Test Heat Alert", color = MutedGray)
                }
            }
        }
    }
}

@Composable
private fun RecentReplyItem(log: ActionLogEntity) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = DarkCard,
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(
                text = log.summary,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = CrispWhite
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = log.command,
                style = MaterialTheme.typography.bodySmall,
                color = MutedGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FloatingCommandBar(
    input: String,
    isListening: Boolean,
    onInputChange: (String) -> Unit,
    onQuickChipClick: (QuickChip) -> Unit,
    onMicClick: () -> Unit,
    onSendClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CarbonBlack.copy(alpha = 0.94f))
            .navigationBarsPadding()
            .imePadding()
            .padding(top = 8.dp, bottom = 14.dp)
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(QUICK_ACTION_CHIPS) { chip ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = DarkCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onQuickChipClick(chip) }
                ) {
                    Text(
                        text = chip.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = CrispWhite,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Surface(
            shape = RoundedCornerShape(28.dp),
            color = DarkCard,
            border = BorderStroke(
                width = 1.dp,
                color = if (isListening) IqooYellow else HairlineBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 8.dp, top = 7.dp, bottom = 7.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (input.isEmpty()) {
                        Text(
                            text = if (isListening) "Listening..." else "Ask Hey iQ...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedGray
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = onInputChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = CrispWhite),
                        cursorBrush = SolidColor(IqooYellow),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSendClick() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (isListening) IqooYellow.copy(alpha = 0.2f) else ElevatedDarkCard)
                        .clickable(onClick = onMicClick)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Voice input",
                        tint = IqooYellow,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(IqooYellow)
                        .clickable(onClick = onSendClick)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "Send",
                        tint = CarbonBlack,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionsSheetContent(
    status: PermissionStatusSnapshot,
    onRequestOverlay: () -> Unit,
    onRequestAccessibility: () -> Unit,
    onRequestMic: () -> Unit,
    onRequestCamera: () -> Unit,
    onRequestDnd: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestBatteryOpt: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 28.dp)
    ) {
        Text(
            text = "Permissions",
            style = MaterialTheme.typography.titleLarge,
            color = CrispWhite
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Enable these so Hey iQ can wake over any app, stay active while the screen is off, and control settings.",
            style = MaterialTheme.typography.bodySmall,
            color = MutedGray
        )
        Spacer(modifier = Modifier.height(16.dp))

        PermissionSheetRow("Display over other apps", status.overlayGranted, onRequestOverlay)
        HorizontalDivider(color = HairlineBorder)
        PermissionSheetRow("Microphone", status.microphoneGranted, onRequestMic)
        HorizontalDivider(color = HairlineBorder)
        PermissionSheetRow("Unrestricted background battery", status.batteryOptimizationIgnored, onRequestBatteryOpt)
        HorizontalDivider(color = HairlineBorder)
        PermissionSheetRow("Accessibility assistant", status.accessibilityGranted, onRequestAccessibility)
        HorizontalDivider(color = HairlineBorder)
        PermissionSheetRow("Camera scan", status.cameraGranted, onRequestCamera)
        HorizontalDivider(color = HairlineBorder)
        PermissionSheetRow("Do Not Disturb control", status.dndAccessGranted, onRequestDnd)
        HorizontalDivider(color = HairlineBorder)
        PermissionSheetRow("Notifications", status.notificationsGranted, onRequestNotifications)
    }
}

@Composable
private fun PermissionSheetRow(
    title: String,
    granted: Boolean,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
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
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Enabled",
                    tint = NominalGreen,
                    modifier = Modifier.size(16.dp)
                )
                Text("Enabled", style = MaterialTheme.typography.labelMedium, color = NominalGreen)
            }
        } else {
            TextButton(onClick = onAction) {
                Text("Allow", color = IqooYellow, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
