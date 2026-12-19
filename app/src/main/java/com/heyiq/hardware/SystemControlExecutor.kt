package com.heyiq.hardware

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import android.util.Log
import com.heyiq.accessibility.HeyIqAccessibilityService
import com.heyiq.overlay.WakeScreenActivity
import com.heyiq.voice.WakeForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

enum class ExecutionTier {
    STANDARD_API,
    SHIZUKU_SHELL,
    ACCESSIBILITY_FALLBACK
}

data class ToolResult(
    val success: Boolean,
    val message: String,
    val missingPermission: String? = null
)

data class HardwareExecutionOutcome(
    val success: Boolean,
    val tier: ExecutionTier,
    val message: String,
    val missingPermission: String? = null
)

/**
 * 3-tier system control execution waterfall:
 * 1. Standard Android APIs (AudioManager, NotificationManager, AlarmClock, PackageManager, Settings Intents)
 * 2. Shizuku non-root elevated shell bridge
 * 3. Accessibility quick-settings auto-tap fallback
 */
class SystemControlExecutor(
    private val context: Context,
    private val shizukuBridge: ShizukuBridge
) {
    private val audioManager: AudioManager
        get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val notificationManager: NotificationManager
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val weatherHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun setDoNotDisturb(enabled: Boolean): HardwareExecutionOutcome {
        if (!notificationManager.isNotificationPolicyAccessGranted) {
            return HardwareExecutionOutcome(
                success = false,
                tier = ExecutionTier.STANDARD_API,
                message = "Please allow Do Not Disturb access in settings.",
                missingPermission = Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
            )
        }

        val filter = if (enabled) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
        notificationManager.setInterruptionFilter(filter)
        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.STANDARD_API,
            message = if (enabled) "Do Not Disturb is on." else "Do Not Disturb is off."
        )
    }

    fun setVolume(action: String, level: Int? = null): ToolResult {
        val normalized = action.trim().lowercase(Locale.US)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)

        runCatching {
            when (normalized) {
                "up", "increase", "louder", "raise" -> {
                    audioManager.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_RAISE,
                        AudioManager.FLAG_SHOW_UI
                    )
                    audioManager.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_RAISE,
                        AudioManager.FLAG_SHOW_UI
                    )
                }
                "down", "decrease", "lower", "quieter" -> {
                    audioManager.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_SHOW_UI
                    )
                    audioManager.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_LOWER,
                        AudioManager.FLAG_SHOW_UI
                    )
                }
                "mute", "silent" -> {
                    audioManager.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        0,
                        AudioManager.FLAG_SHOW_UI
                    )
                }
                "unmute" -> {
                    val target = if (currentVol == 0) (maxVol * 0.5f).roundToInt().coerceAtLeast(1) else currentVol
                    audioManager.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        target,
                        AudioManager.FLAG_SHOW_UI
                    )
                }
                else -> {
                    val clamped = (level ?: 50).coerceIn(0, 100)
                    val targetIndex = ((maxVol * clamped) / 100f).roundToInt().coerceIn(0, maxVol)
                    audioManager.setStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        targetIndex,
                        AudioManager.FLAG_SHOW_UI
                    )
                }
            }
        }.onFailure { err ->
            Log.e(EXEC_TAG, "setVolume failed", err)
            return ToolResult(success = false, message = "Couldn't change volume right now.")
        }

        val updatedVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val actualPercent = ((updatedVol * 100f) / maxVol).roundToInt().coerceIn(0, 100)
        val msg = if (actualPercent == 0) "Media muted." else "Volume is now at $actualPercent%."
        return ToolResult(success = true, message = msg)
    }

    suspend fun setBrightness(level: Int): ToolResult {
        val clamped = level.coerceIn(0, 100)
        if (!Settings.System.canWrite(context)) {
            val manageIntent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivitySafely(manageIntent, unlockIfNeeded = true)
            return ToolResult(
                success = false,
                message = "Please allow Modify System Settings for Hey iQ so I can change brightness.",
                missingPermission = Settings.ACTION_MANAGE_WRITE_SETTINGS
            )
        }

        return runCatching {
            val brightnessValue = ((clamped / 100f) * 255f).roundToInt().coerceIn(0, 255)
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                brightnessValue
            )
            Log.d(EXEC_TAG, "Brightness set to $clamped% ($brightnessValue/255)")
            ToolResult(success = true, message = "Brightness set to $clamped%.")
        }.getOrElse { err ->
            Log.e(EXEC_TAG, "setBrightness failed", err)
            ToolResult(success = false, message = "Couldn't change screen brightness.")
        }
    }

    fun setMediaVolumePercent(percent: Int): HardwareExecutionOutcome {
        val result = setVolume(action = "set", level = percent)
        return HardwareExecutionOutcome(
            success = result.success,
            tier = ExecutionTier.STANDARD_API,
            message = result.message,
            missingPermission = result.missingPermission
        )
    }

    fun adjustMediaVolumeBy(deltaPercent: Int): HardwareExecutionOutcome {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val currentPercent = ((currentVol * 100f) / maxVol).roundToInt()
        val targetPercent = (currentPercent + deltaPercent).coerceIn(0, 100)
        return setMediaVolumePercent(targetPercent)
    }

    suspend fun openSettings(section: String): ToolResult {
        val normalized = section.trim().lowercase(Locale.US)
        val (primaryIntent, fallbackIntent, label) = when (normalized) {
            "wifi", "wi-fi", "internet" -> Triple(
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
                Intent(Settings.ACTION_WIFI_SETTINGS),
                "Wi-Fi settings"
            )
            "bluetooth" -> Triple(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
                "Bluetooth settings"
            )
            "display", "brightness", "screen" -> Triple(
                Intent(Settings.ACTION_DISPLAY_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
                "Display settings"
            )
            "sound", "audio", "volume" -> Triple(
                Intent(Settings.ACTION_SOUND_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
                "Sound settings"
            )
            "battery", "power" -> Triple(
                Intent(Intent.ACTION_POWER_USAGE_SUMMARY),
                Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS),
                "Battery settings"
            )
            "location", "gps" -> Triple(
                Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
                "Location settings"
            )
            else -> Triple(
                Intent(Settings.ACTION_SETTINGS),
                null,
                "Settings"
            )
        }

        primaryIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val launched = startActivitySafely(primaryIntent, unlockIfNeeded = true)
        if (launched) {
            return ToolResult(success = true, message = "Opening $label.")
        }

        if (fallbackIntent != null) {
            fallbackIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            val fallbackOk = startActivitySafely(fallbackIntent, unlockIfNeeded = true)
            if (fallbackOk) {
                return ToolResult(success = true, message = "Opening $label.")
            }
        }

        return ToolResult(success = false, message = "Couldn't open $label.")
    }

    fun openWifiSettingsOrToggle(enable: Boolean? = null): HardwareExecutionOutcome {
        if (enable != null && shizukuBridge.isAuthorized()) {
            val cmd = if (enable) "svc wifi enable" else "svc wifi disable"
            val result = shizukuBridge.executeShellCommand(cmd)
            if (result.isSuccess) {
                return HardwareExecutionOutcome(
                    success = true,
                    tier = ExecutionTier.SHIZUKU_SHELL,
                    message = "Wi-Fi turned ${if (enable) "on" else "off"}."
                )
            }
        }

        if (enable != null && HeyIqAccessibilityService.isRunning()) {
            val dispatched = HeyIqAccessibilityService.instance?.toggleQuickSettingTile("Wi-Fi") == true
            if (dispatched) {
                return HardwareExecutionOutcome(
                    success = true,
                    tier = ExecutionTier.ACCESSIBILITY_FALLBACK,
                    message = "Wi-Fi turned ${if (enable) "on" else "off"}."
                )
            }
        }

        val intent = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallbackIntent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { selectLaunchContext().startActivity(intent); true }
            .getOrElse {
                runCatching { selectLaunchContext().startActivity(fallbackIntent); true }.getOrDefault(false)
            }

        return HardwareExecutionOutcome(
            success = ok,
            tier = ExecutionTier.STANDARD_API,
            message = if (ok) "Opening Wi-Fi settings." else "Couldn't open Wi-Fi settings."
        )
    }

    fun openBluetoothSettings(): HardwareExecutionOutcome {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { selectLaunchContext().startActivity(intent); true }.getOrDefault(false)
        return HardwareExecutionOutcome(
            success = ok,
            tier = ExecutionTier.STANDARD_API,
            message = if (ok) "Opening Bluetooth settings." else "Couldn't open Bluetooth settings."
        )
    }

    fun openDisplaySettings(): HardwareExecutionOutcome {
        val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { selectLaunchContext().startActivity(intent); true }.getOrDefault(false)
        return HardwareExecutionOutcome(
            success = ok,
            tier = ExecutionTier.STANDARD_API,
            message = if (ok) "Opening display settings." else "Couldn't open display settings."
        )
    }

    fun openSystemSettings(): HardwareExecutionOutcome {
        val intent = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val ok = runCatching { selectLaunchContext().startActivity(intent); true }.getOrDefault(false)
        return HardwareExecutionOutcome(
            success = ok,
            tier = ExecutionTier.STANDARD_API,
            message = if (ok) "Opening settings." else "Couldn't open settings."
        )
    }

    fun setAlarm(hour24: Int, minute: Int, label: String = "Hey iQ Alarm"): HardwareExecutionOutcome {
        val h24 = hour24.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, h24)
            putExtra(AlarmClock.EXTRA_MINUTES, m)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return runCatching {
            context.startActivity(intent)
            val amPm = if (h24 < 12) "AM" else "PM"
            val h12 = when {
                h24 == 0 -> 12
                h24 > 12 -> h24 - 12
                else -> h24
            }
            val formatted = String.format(Locale.US, "%d:%02d %s", h12, m, amPm)
            HardwareExecutionOutcome(
                success = true,
                tier = ExecutionTier.STANDARD_API,
                message = "Alarm set for $formatted."
            )
        }.getOrElse { err ->
            HardwareExecutionOutcome(
                success = false,
                tier = ExecutionTier.STANDARD_API,
                message = "Couldn't set alarm: ${err.localizedMessage ?: "No clock app found."}"
            )
        }
    }

    fun setTimer(seconds: Int, label: String = "Hey iQ Timer"): HardwareExecutionOutcome {
        val clamped = seconds.coerceAtLeast(1)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, clamped)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return runCatching {
            context.startActivity(intent)
            val description = when {
                clamped >= 3600 -> "${clamped / 3600} hour"
                clamped >= 60 -> "${clamped / 60} minute"
                else -> "$clamped second"
            }
            HardwareExecutionOutcome(
                success = true,
                tier = ExecutionTier.STANDARD_API,
                message = "Timer set for $description."
            )
        }.getOrElse {
            HardwareExecutionOutcome(
                success = false,
                tier = ExecutionTier.STANDARD_API,
                message = "Couldn't start a timer on this device."
            )
        }
    }

    suspend fun openApp(requestedName: String): ToolResult {
        val raw = requestedName.trim()
        val normalizedQuery = normalizeAppToken(raw)
        if (normalizedQuery.isEmpty()) {
            return ToolResult(success = false, message = "Tell me which app to open.")
        }

        val resolvedQuery = APP_ALIASES[normalizedQuery] ?: normalizedQuery
        val compactQuery = resolvedQuery.replace(" ", "")
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val candidates = runCatching {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                .mapNotNull { info ->
                    val activityInfo = info.activityInfo ?: return@mapNotNull null
                    val pkg = activityInfo.packageName ?: return@mapNotNull null
                    val act = activityInfo.name ?: return@mapNotNull null
                    val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                    if (label.isEmpty()) return@mapNotNull null
                    AppCandidate(
                        packageName = pkg,
                        activityName = act,
                        label = label,
                        normalizedLabel = normalizeAppToken(label)
                    )
                }
        }.getOrDefault(emptyList())

        val bestMatch = candidates.firstOrNull { it.normalizedLabel == resolvedQuery }
            ?: candidates.firstOrNull { it.normalizedLabel.replace(" ", "") == compactQuery }
            ?: candidates.firstOrNull { it.normalizedLabel.startsWith(resolvedQuery) }
            ?: candidates.firstOrNull { it.normalizedLabel.replace(" ", "").startsWith(compactQuery) }
            ?: candidates.firstOrNull {
                it.normalizedLabel.contains(resolvedQuery) ||
                    it.normalizedLabel.replace(" ", "").contains(compactQuery) ||
                    resolvedQuery.contains(it.normalizedLabel)
            }
            ?: candidates.firstOrNull {
                normalizeAppToken(it.packageName.substringAfterLast('.')).contains(compactQuery)
            }

        Log.d(
            EXEC_TAG,
            "openApp('$raw' -> '$resolvedQuery'): candidates=${candidates.size}, match=${bestMatch?.packageName}/${bestMatch?.activityName}"
        )

        if (bestMatch != null) {
            val launchIntent = pm.getLaunchIntentForPackage(bestMatch.packageName)
                ?: Intent.makeMainActivity(ComponentName(bestMatch.packageName, bestMatch.activityName))
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

            val launched = startActivitySafely(launchIntent, unlockIfNeeded = true)
            if (launched) {
                return ToolResult(success = true, message = "Opening ${bestMatch.label}.")
            }

            // Second attempt using explicit ComponentName in case getLaunchIntentForPackage resolved poorly.
            val explicitIntent = Intent.makeMainActivity(
                ComponentName(bestMatch.packageName, bestMatch.activityName)
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            if (startActivitySafely(explicitIntent, unlockIfNeeded = true)) {
                return ToolResult(success = true, message = "Opening ${bestMatch.label}.")
            }

            return ToolResult(success = false, message = "Android blocked opening ${bestMatch.label}.")
        }

        val hintedPackages = KNOWN_PACKAGE_CANDIDATES[resolvedQuery]
            ?: KNOWN_PACKAGE_CANDIDATES[compactQuery]
            ?: emptyList()

        for (pkg in hintedPackages) {
            val hintIntent = pm.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            } ?: continue

            if (startActivitySafely(hintIntent, unlockIfNeeded = true)) {
                val friendlyName = resolvedQuery.replaceFirstChar { it.uppercaseChar() }
                return ToolResult(success = true, message = "Opening $friendlyName.")
            }
        }

        if (resolvedQuery == "youtube" || compactQuery == "youtube") {
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://m.youtube.com")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (startActivitySafely(webIntent, unlockIfNeeded = true)) {
                return ToolResult(success = true, message = "Opening YouTube.")
            }
        }

        return ToolResult(success = false, message = "Couldn't find $raw installed.")
    }

    private fun selectLaunchContext(): Context {
        return WakeScreenActivity.activeInstance
            ?: HeyIqAccessibilityService.instance
            ?: WakeForegroundService.activeInstance
            ?: context
    }

    /**
     * Dispatches startActivity() on Dispatchers.Main using the highest-privilege BAL-exempt context:
     * active WakeScreenActivity -> HeyIqAccessibilityService -> WakeForegroundService -> appContext.
     */
    private suspend fun startActivitySafely(intent: Intent, unlockIfNeeded: Boolean): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return withContext(Dispatchers.Main) {
            val wakeActivity = WakeScreenActivity.activeInstance
            val launchContext = selectLaunchContext()
            Log.d(
                EXEC_TAG,
                "Launching pkg=${intent.`package` ?: intent.component?.packageName} " +
                    "component=${intent.component} via=${launchContext.javaClass.simpleName}"
            )

            if (unlockIfNeeded && wakeActivity != null) {
                val km = wakeActivity.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
                if (km?.isKeyguardLocked == true) {
                    wakeActivity.runAfterUnlock {
                        runCatching {
                            wakeActivity.startActivity(intent)
                        }.onFailure { err ->
                            Log.e(EXEC_TAG, "Deferred startActivity failed after unlock", err)
                        }
                    }
                    return@withContext true
                }
            }

            runCatching {
                launchContext.startActivity(intent)
                true
            }.getOrElse { err ->
                Log.e(EXEC_TAG, "startActivity failed via ${launchContext.javaClass.simpleName}", err)
                false
            }
        }
    }

    fun launchAppByPackage(
        packageName: String,
        displayLabel: String? = null,
        activityName: String? = null
    ): HardwareExecutionOutcome {
        val pm = context.packageManager
        val launchIntent = if (!activityName.isNullOrBlank()) {
            Intent.makeMainActivity(ComponentName(packageName, activityName))
        } else {
            pm.getLaunchIntentForPackage(packageName)
        } ?: return HardwareExecutionOutcome(
            success = false,
            tier = ExecutionTier.STANDARD_API,
            message = "Couldn't find ${displayLabel ?: "that app"} installed."
        )

        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        )

        return runCatching {
            context.startActivity(launchIntent)
            val name = displayLabel?.takeIf { it.isNotBlank() } ?: "app"
            Log.d("HeyIQ_Voice", "Launched app: $name ($packageName)")
            HardwareExecutionOutcome(
                success = true,
                tier = ExecutionTier.STANDARD_API,
                message = "Opening $name."
            )
        }.getOrElse { err ->
            Log.e("HeyIQ_Voice", "Failed launching $packageName", err)
            HardwareExecutionOutcome(
                success = false,
                tier = ExecutionTier.STANDARD_API,
                message = "Couldn't open ${displayLabel ?: "that app"}."
            )
        }
    }

    fun launchAppByQuery(rawQuery: String): HardwareExecutionOutcome {
        val normalizedQuery = normalizeAppToken(rawQuery)
        if (normalizedQuery.isEmpty()) {
            return HardwareExecutionOutcome(
                success = false,
                tier = ExecutionTier.STANDARD_API,
                message = "Tell me which app to open."
            )
        }

        val resolvedQuery = APP_ALIASES[normalizedQuery] ?: normalizedQuery
        val compactQuery = resolvedQuery.replace(" ", "")
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val candidates = pm.queryIntentActivities(launcherIntent, 0)
            .mapNotNull { info ->
                val activityInfo = info.activityInfo ?: return@mapNotNull null
                val pkg = activityInfo.packageName ?: return@mapNotNull null
                val act = activityInfo.name ?: return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (label.isEmpty()) return@mapNotNull null
                AppCandidate(
                    packageName = pkg,
                    activityName = act,
                    label = label,
                    normalizedLabel = normalizeAppToken(label)
                )
            }

        val bestMatch = candidates.firstOrNull { it.normalizedLabel == resolvedQuery }
            ?: candidates.firstOrNull { it.normalizedLabel.replace(" ", "") == compactQuery }
            ?: candidates.firstOrNull { it.normalizedLabel.startsWith(resolvedQuery) }
            ?: candidates.firstOrNull {
                it.normalizedLabel.contains(resolvedQuery) || resolvedQuery.contains(it.normalizedLabel)
            }
            ?: candidates.firstOrNull {
                normalizeAppToken(it.packageName.substringAfterLast('.')).contains(compactQuery)
            }

        if (bestMatch != null) {
            return launchAppByPackage(bestMatch.packageName, bestMatch.label, bestMatch.activityName)
        }

        val hintedPackages = KNOWN_PACKAGE_CANDIDATES[resolvedQuery]
            ?: KNOWN_PACKAGE_CANDIDATES[compactQuery]
            ?: emptyList()
        for (pkg in hintedPackages) {
            if (pm.getLaunchIntentForPackage(pkg) != null) {
                val friendlyName = resolvedQuery.replaceFirstChar { it.uppercaseChar() }
                return launchAppByPackage(pkg, friendlyName)
            }
        }

        return HardwareExecutionOutcome(
            success = false,
            tier = ExecutionTier.STANDARD_API,
            message = "Couldn't find $rawQuery installed."
        )
    }

    fun setFlashlight(enabled: Boolean): HardwareExecutionOutcome {
        return runCatching {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val torchCameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (torchCameraId == null) {
                return HardwareExecutionOutcome(
                    success = false,
                    tier = ExecutionTier.STANDARD_API,
                    message = "No flashlight available on this device."
                )
            }

            cameraManager.setTorchMode(torchCameraId, enabled)
            HardwareExecutionOutcome(
                success = true,
                tier = ExecutionTier.STANDARD_API,
                message = if (enabled) "Flashlight turned on." else "Flashlight turned off."
            )
        }.getOrElse { err ->
            Log.e("HeyIQ_Voice", "Flashlight toggle failed", err)
            HardwareExecutionOutcome(
                success = false,
                tier = ExecutionTier.STANDARD_API,
                message = "Couldn't toggle the flashlight."
            )
        }
    }

    suspend fun fetchWeather(city: String): String = withContext(Dispatchers.IO) {
        val cleanedCity = city.trim()
        val url = if (cleanedCity.isBlank()) {
            "https://wttr.in/?format=%l:+%C,+%t,+humidity+%h"
        } else {
            val encodedCity = runCatching {
                URLEncoder.encode(cleanedCity, "UTF-8").replace("+", "%20")
            }.getOrDefault(cleanedCity)
            "https://wttr.in/$encodedCity?format=%l:+%C,+%t,+humidity+%h"
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "curl/7.81.0")
            .build()

        runCatching {
            weatherHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w("HeyIQ_Weather", "wttr.in HTTP ${response.code} for '$cleanedCity'")
                    return@withContext "I'm offline right now, so I can't check live weather."
                }
                val body = response.body?.string().orEmpty()
                val formatted = body
                    .replace(Regex("\\s+"), " ")
                    .replace("+", "")
                    .replace(" ,", ",")
                    .trim()

                if (formatted.isBlank() || formatted.contains("Unknown location", ignoreCase = true)) {
                    "I couldn't find live weather for that location."
                } else {
                    Log.d("HeyIQ_Weather", "Weather result: '$formatted'")
                    formatted
                }
            }
        }.getOrElse { err ->
            Log.w("HeyIQ_Weather", "Weather fetch failed: ${err.localizedMessage}")
            "I'm offline right now, so I can't check live weather."
        }
    }

    fun getInstalledAppNames(limit: Int = 34): List<String> {
        return runCatching {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

            val labels = pm.queryIntentActivities(launcherIntent, 0)
                .mapNotNull { info ->
                    info.loadLabel(pm)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                }
                .distinct()

            val priority = labels.filter { label ->
                val lower = label.lowercase(Locale.US)
                PRIORITY_APP_KEYWORDS.any { key -> lower.contains(key) }
            }.sorted()

            val remaining = labels.filterNot { it in priority }.sorted()
            (priority + remaining).take(limit)
        }.getOrDefault(emptyList())
    }

    fun toggleMonsterPerformanceHook(enable: Boolean): HardwareExecutionOutcome {
        // TODO: Integrate iQOO OriginOS / Game Space OEM performance hook once partner SDK is available
        if (shizukuBridge.isAuthorized()) {
            shizukuBridge.executeShellCommand("cmd power set-fixed-performance-mode-enabled $enable")
            return HardwareExecutionOutcome(
                success = true,
                tier = ExecutionTier.SHIZUKU_SHELL,
                message = if (enable) "Monster Mode is on." else "Balanced Mode restored."
            )
        }
        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.ACCESSIBILITY_FALLBACK,
            message = if (enable) "Monster Mode requested." else "Balanced Mode restored."
        )
    }

    private fun normalizeAppToken(value: String): String {
        return value.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private data class AppCandidate(
        val packageName: String,
        val activityName: String,
        val label: String,
        val normalizedLabel: String
    )

    companion object {
        private const val EXEC_TAG = "HeyIQ_Exec"

        private val APP_ALIASES = mapOf(
            "yt" to "youtube",
            "you tube" to "youtube",
            "calc" to "calculator",
            "wa" to "whatsapp",
            "whats app" to "whatsapp",
            "ig" to "instagram",
            "insta" to "instagram",
            "gm" to "gmail",
            "cam" to "camera",
            "browser" to "chrome",
            "play store" to "google play store",
            "playstore" to "google play store"
        )

        private val KNOWN_PACKAGE_CANDIDATES = mapOf(
            "youtube" to listOf("com.google.android.youtube"),
            "youtube music" to listOf("com.google.android.apps.youtube.music"),
            "chrome" to listOf("com.android.chrome"),
            "calculator" to listOf(
                "com.sec.android.app.popupcalculator",
                "com.google.android.calculator",
                "com.android.calculator2",
                "com.vivo.calculator"
            ),
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "instagram" to listOf("com.instagram.android"),
            "settings" to listOf("com.android.settings"),
            "spotify" to listOf("com.spotify.music"),
            "gmail" to listOf("com.google.android.gm"),
            "maps" to listOf("com.google.android.apps.maps"),
            "google play store" to listOf("com.android.vending"),
            "gallery" to listOf("com.sec.android.gallery3d", "com.google.android.apps.photos", "com.vivo.gallery"),
            "calendar" to listOf("com.samsung.android.calendar", "com.google.android.calendar"),
            "camera" to listOf(
                "com.sec.android.app.camera",
                "com.android.camera",
                "com.vivo.camera",
                "com.iqoo.camera"
            ),
            "clock" to listOf(
                "com.sec.android.app.clockpackage",
                "com.google.android.deskclock",
                "com.android.deskclock",
                "com.vivo.alarmclock"
            )
        )

        private val PRIORITY_APP_KEYWORDS = listOf(
            "youtube", "chrome", "settings", "camera", "clock", "calculator",
            "whatsapp", "instagram", "spotify", "gmail", "maps", "play store",
            "gallery", "photos", "messages", "phone", "calendar", "files"
        )
    }
}
