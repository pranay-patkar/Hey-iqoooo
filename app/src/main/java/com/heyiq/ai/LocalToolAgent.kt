package com.heyiq.ai

import android.util.Log
import com.heyiq.hardware.ExecutionTier
import com.heyiq.hardware.HardwareExecutionOutcome
import com.heyiq.hardware.SystemControlExecutor
import com.heyiq.hardware.ThermalBatteryMonitor
import com.heyiq.router.CommandResult
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ToolExecutionResult(
    val commandResult: CommandResult,
    val shouldAutoCloseOverlay: Boolean = false
)

/**
 * Real on-device LLM tool-calling agent powered by Qwen 2.5 0.5B Instruct via MediaPipe.
 * Zero hardcoded keyword/regex intent matching: sends raw user speech + dynamic phone context
 * in Qwen ChatML format, parses the structured JSON tool call, and executes it via SystemControlExecutor.
 */
class LocalToolAgent(
    private val llmEngine: OnDeviceLlmEngine,
    private val systemControlExecutor: SystemControlExecutor,
    private val thermalBatteryMonitor: ThermalBatteryMonitor
) {
    suspend fun process(rawUserText: String): ToolExecutionResult {
        val startMs = System.currentTimeMillis()
        val userText = rawUserText.trim()
        if (userText.isEmpty()) {
            return ToolExecutionResult(
                commandResult = CommandResult.Error("Please say or type a command.")
            )
        }

        if (!llmEngine.isModelFileAvailable()) {
            return ToolExecutionResult(
                commandResult = CommandResult.Error(
                    "Local AI model not downloaded yet. Tap Download Model in Hey iQ."
                )
            )
        }

        val prompt = buildChatMlPrompt(userText)
        val generation = llmEngine.generate(prompt)
        val latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)

        val rawOutput = generation.getOrElse { err ->
            Log.e(LOG_TAG, "Local LLM failed for '$userText'", err)
            return ToolExecutionResult(
                commandResult = CommandResult.Error(
                    "Local AI couldn't respond right now. Please try again."
                )
            )
        }

        val cleanedOutput = rawOutput
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .trim()

        val jsonText = extractFirstJsonObject(cleanedOutput)
        if (jsonText == null) {
            val directReply = cleanedOutput.ifBlank { "I'm ready to help." }
            return ToolExecutionResult(
                commandResult = CommandResult.LocalExecuted(
                    summary = directReply,
                    tier = ExecutionTier.STANDARD_API,
                    latencyMs = latencyMs
                )
            )
        }

        val parsed = runCatching { JSONObject(jsonText) }.getOrNull()
        if (parsed == null) {
            return ToolExecutionResult(
                commandResult = CommandResult.LocalExecuted(
                    summary = cleanedOutput.ifBlank { "Done." },
                    tier = ExecutionTier.STANDARD_API,
                    latencyMs = latencyMs
                )
            )
        }

        val tool = parsed.optString("tool", "reply").trim().lowercase(Locale.US)
        val llmReply = parsed.optString("reply", "").trim()
        Log.d(LOG_TAG, "Parsed tool='$tool' json=$jsonText")

        return executeTool(tool, parsed, llmReply, latencyMs)
    }

    private fun executeTool(
        tool: String,
        args: JSONObject,
        llmReply: String,
        latencyMs: Long
    ): ToolExecutionResult {
        return when (tool) {
            "open_app" -> {
                val appName = args.optString("app", "").trim()
                val outcome = systemControlExecutor.launchAppByQuery(appName)
                val replyText = if (outcome.success) {
                    llmReply.ifBlank { outcome.message }
                } else {
                    outcome.message
                }
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs),
                    shouldAutoCloseOverlay = outcome.success
                )
            }

            "set_volume" -> {
                val rawLevel = args.opt("level")
                val outcome = when (rawLevel) {
                    is Number -> systemControlExecutor.setMediaVolumePercent(rawLevel.toInt())
                    is String -> {
                        val normalized = rawLevel.trim().lowercase(Locale.US)
                        val numeric = normalized.toIntOrNull()
                        when {
                            numeric != null -> systemControlExecutor.setMediaVolumePercent(numeric)
                            normalized == "up" || normalized == "increase" || normalized == "louder" ->
                                systemControlExecutor.adjustMediaVolumeBy(20)
                            normalized == "down" || normalized == "decrease" || normalized == "lower" ->
                                systemControlExecutor.adjustMediaVolumeBy(-20)
                            normalized == "mute" || normalized == "silent" ->
                                systemControlExecutor.setMediaVolumePercent(0)
                            else -> systemControlExecutor.setMediaVolumePercent(50)
                        }
                    }
                    else -> systemControlExecutor.setMediaVolumePercent(50)
                }
                val replyText = if (outcome.success) llmReply.ifBlank { outcome.message } else outcome.message
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs)
                )
            }

            "set_alarm" -> {
                val hour = args.optInt("hour", 7).coerceIn(0, 23)
                val minute = args.optInt("minute", 0).coerceIn(0, 59)
                val outcome = systemControlExecutor.setAlarm(hour24 = hour, minute = minute)
                val replyText = if (outcome.success) llmReply.ifBlank { outcome.message } else outcome.message
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs)
                )
            }

            "set_dnd" -> {
                val enabled = args.optBoolean("enabled", true)
                val outcome = systemControlExecutor.setDoNotDisturb(enabled)
                val replyText = if (outcome.success) llmReply.ifBlank { outcome.message } else outcome.message
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs)
                )
            }

            "set_flashlight" -> {
                val enabled = args.optBoolean("enabled", true)
                val outcome = systemControlExecutor.setFlashlight(enabled)
                val replyText = if (outcome.success) llmReply.ifBlank { outcome.message } else outcome.message
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs)
                )
            }

            "open_settings" -> {
                val section = args.optString("section", "main").trim().lowercase(Locale.US)
                val outcome = when (section) {
                    "wifi", "wi-fi", "internet" -> systemControlExecutor.openWifiSettingsOrToggle(null)
                    "bluetooth" -> systemControlExecutor.openBluetoothSettings()
                    "display", "brightness" -> systemControlExecutor.openDisplaySettings()
                    else -> systemControlExecutor.openSystemSettings()
                }
                val replyText = if (outcome.success) llmReply.ifBlank { outcome.message } else outcome.message
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs),
                    shouldAutoCloseOverlay = outcome.success
                )
            }

            "device_health" -> {
                val snap = thermalBatteryMonitor.thermalState.value
                val tempC = snap.temperatureCelsius.toInt()
                val fallback = if (snap.isAlertTriggered) {
                    "Your phone is getting warm at $tempC°C with ${snap.batteryLevelPercent}% battery."
                } else {
                    "Your phone is cool at $tempC°C with ${snap.batteryLevelPercent}% battery."
                }
                ToolExecutionResult(
                    commandResult = CommandResult.LocalExecuted(
                        summary = llmReply.ifBlank { fallback },
                        tier = ExecutionTier.STANDARD_API,
                        latencyMs = latencyMs
                    )
                )
            }

            else -> {
                ToolExecutionResult(
                    commandResult = CommandResult.LocalExecuted(
                        summary = llmReply.ifBlank { "I'm ready to help." },
                        tier = ExecutionTier.STANDARD_API,
                        latencyMs = latencyMs
                    )
                )
            }
        }
    }

    private fun outcomeToCommandResult(
        outcome: HardwareExecutionOutcome,
        replyText: String,
        latencyMs: Long
    ): CommandResult {
        return when {
            outcome.success -> CommandResult.LocalExecuted(
                summary = replyText,
                tier = outcome.tier,
                latencyMs = latencyMs
            )
            !outcome.missingPermission.isNullOrBlank() -> CommandResult.NeedsPermission(
                reason = outcome.message,
                settingsAction = outcome.missingPermission
            )
            else -> CommandResult.Error(outcome.message)
        }
    }

    private fun buildChatMlPrompt(userText: String): String {
        val installedApps = systemControlExecutor.getInstalledAppNames(limit = 34)
        val appsListText = if (installedApps.isEmpty()) {
            "YouTube, Chrome, Settings, Camera, Clock, Calculator"
        } else {
            installedApps.joinToString(", ")
        }

        val thermal = thermalBatteryMonitor.thermalState.value
        val tempC = thermal.temperatureCelsius.toInt()
        val thermalStatus = if (thermal.isAlertTriggered) "Warm" else "Cool"
        val chargingLabel = if (thermal.isCharging) "charging" else "not charging"
        val nowText = SimpleDateFormat("h:mm a, EEEE MMM d", Locale.getDefault()).format(Date())

        val systemPrompt = """
You are Hey iQ, an on-device AI assistant on Android.
Respond ONLY with ONE valid JSON object (no markdown, no explanation).

Tools:
- {"tool":"open_app","app":"<exact app name>","reply":"Opening <app>."}
- {"tool":"set_volume","level":<0-100 or "up"/"down"/"mute">,"reply":"..."}
- {"tool":"set_alarm","hour":<0-23>,"minute":<0-59>,"reply":"..."}
- {"tool":"set_dnd","enabled":<true/false>,"reply":"..."}
- {"tool":"set_flashlight","enabled":<true/false>,"reply":"..."}
- {"tool":"open_settings","section":"wifi|bluetooth|display|main","reply":"..."}
- {"tool":"device_health","reply":"..."}
- {"tool":"reply","reply":"<short 1-2 sentence conversational answer>"}

Rules:
1. Match spoken or split app names to the closest exact name in Installed Apps (e.g. "you tube" -> "YouTube").
2. Keep "reply" concise (1-2 natural spoken sentences).
3. Use "reply" for general questions, greetings, time/date, or conversation.

Installed Apps: $appsListText
Device Health: Battery ${thermal.batteryLevelPercent}% ($chargingLabel), Temperature ${tempC}°C ($thermalStatus)
Current Time: $nowText
        """.trimIndent()

        return "<|im_start|>system\n$systemPrompt<|im_end|>\n<|im_start|>user\n$userText<|im_end|>\n<|im_start|>assistant\n"
    }

    private fun extractFirstJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start == -1) return null

        var depth = 0
        var inString = false
        var escaped = false

        for (i in start until text.length) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) {
                        return text.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }

    companion object {
        private const val LOG_TAG = "HeyIQ_LLM"
    }
}
