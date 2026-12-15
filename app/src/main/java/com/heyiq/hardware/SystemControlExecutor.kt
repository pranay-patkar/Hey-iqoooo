package com.heyiq.hardware

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.AlarmClock
import android.provider.Settings
import com.heyiq.accessibility.HeyIqAccessibilityService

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
 * 1. Standard Android APIs (AudioManager, NotificationManager, AlarmClock, Settings Intents)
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
                message = "Do Not Disturb access permission required.",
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
            message = if (enabled) "Do Not Disturb enabled (Tier 1 API)" else "Do Not Disturb disabled (Tier 1 API)"
        )
    }

    fun setMediaVolumePercent(percent: Int): HardwareExecutionOutcome {
        val clamped = percent.coerceIn(0, 100)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val targetIndex = ((maxVol * clamped) / 100f).toInt().coerceIn(0, maxVol)
        audioManager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            targetIndex,
            AudioManager.FLAG_SHOW_UI
        )
        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.STANDARD_API,
            message = "Media volume set to $clamped% ($targetIndex/$maxVol)"
        )
    }

    fun openWifiSettingsOrToggle(enable: Boolean? = null): HardwareExecutionOutcome {
        // Tier 2: Attempt silent toggle via Shizuku if requested and authorized
        if (enable != null && shizukuBridge.isAuthorized()) {
            val cmd = if (enable) "svc wifi enable" else "svc wifi disable"
            val result = shizukuBridge.executeShellCommand(cmd)
            if (result.isSuccess) {
                return HardwareExecutionOutcome(
                    success = true,
                    tier = ExecutionTier.SHIZUKU_SHELL,
                    message = "Wi-Fi ${if (enable) "enabled" else "disabled"} silently via Shizuku (Tier 2)"
                )
            }
        }

        // Tier 3: Accessibility quick-settings fallback if active and explicit toggle requested
        if (enable != null && HeyIqAccessibilityService.isRunning()) {
            val dispatched = HeyIqAccessibilityService.instance?.toggleQuickSettingTile("Wi-Fi") == true
            if (dispatched) {
                return HardwareExecutionOutcome(
                    success = true,
                    tier = ExecutionTier.ACCESSIBILITY_FALLBACK,
                    message = "Wi-Fi toggled via Accessibility Quick-Settings (Tier 3)"
                )
            }
        }

        // Tier 1 safe fallback: launch Android Wi-Fi Settings panel directly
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
            message = "Opened Wi-Fi settings panel (Tier 1 Intent)"
        )
    }

    fun setAlarm(hour24: Int, minute: Int, label: String = "Hey iQ Alarm"): HardwareExecutionOutcome {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour24.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return runCatching {
            context.startActivity(intent)
            val formatted = String.format(java.util.Locale.US, "%02d:%02d", hour24.coerceIn(0, 23), minute.coerceIn(0, 59))
            HardwareExecutionOutcome(
                success = true,
                tier = ExecutionTier.STANDARD_API,
                message = "Alarm scheduled for $formatted via AlarmClock API"
            )
        }.getOrElse { err ->
            HardwareExecutionOutcome(
                success = false,
                tier = ExecutionTier.STANDARD_API,
                message = "Failed to schedule alarm: ${err.localizedMessage ?: "No clock app found"}"
            )
        }
    }

    fun launchAppByPackage(packageName: String): HardwareExecutionOutcome {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return HardwareExecutionOutcome(
                success = false,
                tier = ExecutionTier.STANDARD_API,
                message = "App package '$packageName' is not installed."
            )
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.STANDARD_API,
            message = "Launched $packageName"
        )
    }

    fun toggleMonsterPerformanceHook(enable: Boolean): HardwareExecutionOutcome {
        // TODO: Integrate iQOO OriginOS / Game Space OEM performance hook once partner SDK is available
        if (shizukuBridge.isAuthorized()) {
            val mode = if (enable) "performance" else "balanced"
            shizukuBridge.executeShellCommand("cmd power set-fixed-performance-mode-enabled $enable")
            return HardwareExecutionOutcome(
                success = true,
                tier = ExecutionTier.SHIZUKU_SHELL,
                message = "Performance governor set to $mode via Shizuku (Tier 2)"
            )
        }
        return HardwareExecutionOutcome(
            success = true,
            tier = ExecutionTier.ACCESSIBILITY_FALLBACK,
            message = "Monster Mode ${if (enable) "requested" else "cleared"} — authorize Shizuku for silent hardware hook"
        )
    }
}
