package com.heyiq.router

import com.heyiq.agent.CloudPlannerClient
import com.heyiq.hardware.ExecutionTier
import com.heyiq.hardware.SystemControlExecutor
import com.heyiq.hardware.ThermalBatteryMonitor
import kotlin.system.measureTimeMillis

/**
 * Hybrid Edge + Cloud Intent Router.
 * Catches system/hardware commands offline in under 200ms using deterministic keyword & regex rules.
 * Multi-step or cross-app commands escalate cleanly to CloudPlannerClient with the live UI tree.
 */
class IntentRouter(
    private val systemControlExecutor: SystemControlExecutor,
    private val thermalBatteryMonitor: ThermalBatteryMonitor,
    private val cloudPlannerClient: CloudPlannerClient
) {
    private val volumeRegex = Regex("""(?:volume|sound)\D*(\d{1,3})\s*%?""", RegexOption.IGNORE_CASE)
    private val alarmRegex = Regex(
        """alarm(?:\s+for)?\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""",
        RegexOption.IGNORE_CASE
    )

    suspend fun route(
        rawCommand: String,
        uiTreeJson: String = "[]"
    ): CommandResult {
        val command = rawCommand.trim()
        if (command.isEmpty()) {
            return CommandResult.Error("Command cannot be empty.")
        }

        val lower = command.lowercase()
        val isMultiStepCrossApp =
            (lower.contains("whatsapp") || lower.contains("reply") || lower.contains("cab") || lower.contains("eta"))

        if (!isMultiStepCrossApp) {
            tryLocalFastPath(lower)?.let { return it }
        }

        // Escalate complex or unseen commands to Cloud Planner
        var result: CommandResult = CommandResult.Error("Cloud planner did not return a plan.")
        val elapsed = measureTimeMillis {
            val plan = cloudPlannerClient.planActions(
                userPrompt = command,
                uiTreeJson = uiTreeJson
            )
            result = CommandResult.CloudPlanned(
                summary = plan.summary,
                actions = plan.actions,
                latencyMs = 0L
            )
        }
        return when (val r = result) {
            is CommandResult.CloudPlanned -> r.copy(latencyMs = elapsed)
            else -> r
        }
    }

    private fun tryLocalFastPath(lower: String): CommandResult? {
        val startMs = System.currentTimeMillis()

        // 1. Do Not Disturb (e.g., "turn on DND", "disable do not disturb")
        if (lower.contains("dnd") || lower.contains("do not disturb")) {
            val enable = !lower.contains("off") && !lower.contains("disable")
            val outcome = systemControlExecutor.setDoNotDisturb(enable)
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            return if (outcome.success) {
                CommandResult.LocalExecuted(outcome.message, outcome.tier, latency)
            } else {
                CommandResult.NeedsPermission(
                    reason = outcome.message,
                    settingsAction = outcome.missingPermission.orEmpty()
                )
            }
        }

        // 2. Media volume percentage (e.g., "set volume to 50%")
        val volMatch = volumeRegex.find(lower)
        if (volMatch != null) {
            val percent = volMatch.groupValues[1].toIntOrNull() ?: 50
            val outcome = systemControlExecutor.setMediaVolumePercent(percent)
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            return CommandResult.LocalExecuted(outcome.message, outcome.tier, latency)
        }

        // 3. Wi-Fi settings or toggle (e.g., "open Wi-Fi settings", "turn off Wi-Fi")
        if (lower.contains("wi-fi") || lower.contains("wifi")) {
            val explicitToggle: Boolean? = when {
                lower.contains("open") || lower.contains("settings") -> null
                lower.contains("off") || lower.contains("disable") -> false
                lower.contains("on") || lower.contains("enable") -> true
                else -> null
            }
            val outcome = systemControlExecutor.openWifiSettingsOrToggle(explicitToggle)
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            return CommandResult.LocalExecuted(outcome.message, outcome.tier, latency)
        }

        // 4. Alarm scheduling (e.g., "set alarm for 7 AM", "set alarm for 6:30 PM")
        if (lower.contains("alarm")) {
            val match = alarmRegex.find(lower)
            var hour = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 7
            val minute = match?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
            val meridiem = match?.groupValues?.getOrNull(3)?.lowercase().orEmpty()
            if (meridiem == "pm" && hour in 1..11) hour += 12
            if (meridiem == "am" && hour == 12) hour = 0

            val outcome = systemControlExecutor.setAlarm(hour24 = hour, minute = minute)
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            return if (outcome.success) {
                CommandResult.LocalExecuted(outcome.message, outcome.tier, latency)
            } else {
                CommandResult.Error(outcome.message)
            }
        }

        // 5. Battery & Thermal Telemetry check (e.g., "check battery temperature")
        if (lower.contains("temperature") || lower.contains("thermal") || lower.contains("battery temp") || lower.contains("check temp")) {
            val snap = thermalBatteryMonitor.thermalState.value
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val tempLabel = if (snap.isAlertTriggered) "Getting warm" else "Cool"
            val summary = "${snap.temperatureCelsius.toInt()}°C · $tempLabel (Battery ${snap.batteryLevelPercent}%)"
            return CommandResult.LocalExecuted(summary, ExecutionTier.STANDARD_API, latency)
        }

        // 6. Monster Mode / Performance hook
        if (lower.contains("monster mode") || lower.contains("performance mode")) {
            val enable = !lower.contains("off") && !lower.contains("disable")
            val outcome = systemControlExecutor.toggleMonsterPerformanceHook(enable)
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            return CommandResult.LocalExecuted(outcome.message, outcome.tier, latency)
        }

        return null
    }
}
