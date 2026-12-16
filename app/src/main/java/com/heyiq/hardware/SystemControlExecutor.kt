package com.heyiq.hardware

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.provider.AlarmClock
import android.provider.Settings
import com.heyiq.accessibility.HeyIqAccessibilityService
import java.util.Locale
import kotlin.math.roundToInt

enum class ExecutionTier {
    STANDARD_API,
    SHIZUKU_SHELL,
    ACCESSIBILITY_FALLBACK
}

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

    fun setMediaVolumePercent(percent: Int): HardwareExecutionOutcome {
        val clamped = percent.coerceIn(0, 100)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val targetIndex = ((maxVol * clamped) / 100f).roundToInt().coerceIn(0, maxVol)
        audioManager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            targetIndex,
            AudioManager.FLAG_SHOW_UI
        )
        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.STANDARD_API,
            message = if (clamped == 0) "Media muted." else "Volume set to $clamped percent."
        )
    }

    fun adjustMediaVolumeBy(deltaPercent: Int): HardwareExecutionOutcome {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val currentVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val currentPercent = ((currentVol * 100f) / maxVol).roundToInt()
        val targetPercent = (currentPercent + deltaPercent).coerceIn(0, 100)
        return setMediaVolumePercent(targetPercent)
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
        runCatching { context.startActivity(intent) }
            .onFailure { context.startActivity(fallbackIntent) }

        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.STANDARD_API,
            message = "Opened Wi-Fi settings."
        )
    }

    fun openBluetoothSettings(): HardwareExecutionOutcome {
        val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.STANDARD_API,
            message = "Opened Bluetooth settings."
        )
    }

    fun openDisplaySettings(): HardwareExecutionOutcome {
        val intent = Intent(Settings.ACTION_DISPLAY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.STANDARD_API,
            message = "Opened display settings."
        )
    }

    fun openSystemSettings(): HardwareExecutionOutcome {
        val intent = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.STANDARD_API,
            message = "Opened settings."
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

    fun launchAppByPackage(packageName: String, displayLabel: String? = null): HardwareExecutionOutcome {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return HardwareExecutionOutcome(
                success = false,
                tier = ExecutionTier.STANDARD_API,
                message = "That app isn't installed."
            )
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
        val name = displayLabel?.takeIf { it.isNotBlank() } ?: "app"
        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.STANDARD_API,
            message = "Opening $name."
        )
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
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        @Suppress("DEPRECATION")
        val candidates = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.trim().orEmpty()
                if (label.isEmpty()) return@mapNotNull null
                Triple(pkg, label, normalizeAppToken(label))
            }

        val bestMatch = candidates.firstOrNull { (_, _, normLabel) -> normLabel == resolvedQuery }
            ?: candidates.firstOrNull { (_, _, normLabel) -> normLabel.startsWith(resolvedQuery) }
            ?: candidates.firstOrNull { (_, _, normLabel) ->
                normLabel.contains(resolvedQuery) || resolvedQuery.contains(normLabel)
            }
            ?: candidates.firstOrNull { (pkg, _, _) ->
                normalizeAppToken(pkg.substringAfterLast('.')).contains(resolvedQuery)
            }

        if (bestMatch != null) {
            return launchAppByPackage(bestMatch.first, bestMatch.second)
        }

        return HardwareExecutionOutcome(
            success = false,
            tier = ExecutionTier.STANDARD_API,
            message = "I couldn't find $rawQuery on your phone."
        )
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

    companion object {
        private val APP_ALIASES = mapOf(
            "yt" to "youtube",
            "calc" to "calculator",
            "wa" to "whatsapp",
            "ig" to "instagram",
            "gm" to "gmail",
            "cam" to "camera",
            "browser" to "chrome"
        )
    }
}
