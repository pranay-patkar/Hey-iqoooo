package com.heyiq.ai

import android.util.Log
import com.heyiq.hardware.ExecutionTier
import com.heyiq.hardware.HardwareExecutionOutcome
import com.heyiq.hardware.SystemControlExecutor
import com.heyiq.hardware.ThermalBatteryMonitor
import com.heyiq.hardware.ToolResult
import com.heyiq.router.CommandResult
import org.json.JSONObject
import java.util.Locale

data class ToolExecutionResult(
    val commandResult: CommandResult,
    val shouldAutoCloseOverlay: Boolean = false
)

/**
 * Speed-optimized offline fallback agent powered by Qwen 2.5 0.5B Instruct via MediaPipe.
 * Uses an ultra-short (<80 tokens) system prompt with zero hardcoded Q&A examples and a single
 * fast inference pass.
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
                    "I'm offline right now. Try again once connected or after downloading the offline model."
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

        Log.d(LOG_TAG, "User='$userText' | Raw='$rawOutput' (${latencyMs}ms)")

        val cleanedRaw = sanitizeModelOutput(rawOutput)
        val jsonText = extractFirstJsonObject(cleanedRaw)

        if (jsonText != null) {
            val parsed = runCatching { JSONObject(jsonText) }.getOrNull()
            if (parsed != null) {
                val tool = parsed.optString("tool", "reply").trim().lowercase(Locale.US)
                val llmReply = extractReplyFromJson(parsed)
                Log.d(LOG_TAG, "Parsed tool='$tool' reply='$llmReply' json=$jsonText")

                if (tool in ACTION_TOOLS) {
                    return executeTool(tool, parsed, latencyMs)
                }

                if (isValidSpokenReply(llmReply)) {
                    return ToolExecutionResult(
                        commandResult = CommandResult.LocalExecuted(
                            summary = llmReply,
                            tier = ExecutionTier.STANDARD_API,
                            latencyMs = latencyMs
                        ),
                        shouldAutoCloseOverlay = false
                    )
                }
            }
        } else {
            val directReply = cleanReplyText(cleanedRaw)
            if (isValidSpokenReply(directReply)) {
                return ToolExecutionResult(
                    commandResult = CommandResult.LocalExecuted(
                        summary = directReply,
                        tier = ExecutionTier.STANDARD_API,
                        latencyMs = latencyMs
                    ),
                    shouldAutoCloseOverlay = false
                )
            }
        }

        return ToolExecutionResult(
            commandResult = CommandResult.Error(
                "Sorry, I couldn't answer that right now. Please try again."
            ),
            shouldAutoCloseOverlay = false
        )
    }

    private suspend fun executeTool(
        tool: String,
        args: JSONObject,
        latencyMs: Long
    ): ToolExecutionResult {
        return when (tool) {
            "open_app" -> {
                val appName = args.optString("app_name", args.optString("app", "")).trim()
                val result = systemControlExecutor.openApp(appName)
                ToolExecutionResult(
                    commandResult = toolResultToCommandResult(result, latencyMs),
                    shouldAutoCloseOverlay = result.success
                )
            }

            "get_weather" -> {
                val city = args.optString("city", "").trim()
                val weatherText = systemControlExecutor.fetchWeather(city)
                ToolExecutionResult(
                    commandResult = CommandResult.LocalExecuted(
                        summary = weatherText,
                        tier = ExecutionTier.STANDARD_API,
                        latencyMs = latencyMs
                    ),
                    shouldAutoCloseOverlay = false
                )
            }

            "set_volume" -> {
                val actionArg = args.optString("action", "").trim().lowercase(Locale.US)
                val rawLevel = args.opt("level")
                val result = when {
                    actionArg.isNotEmpty() -> {
                        val levelInt = (rawLevel as? Number)?.toInt()
                            ?: (rawLevel as? String)?.trim()?.toIntOrNull()
                        systemControlExecutor.setVolume(action = actionArg, level = levelInt)
                    }
                    rawLevel is Number -> systemControlExecutor.setVolume("set", rawLevel.toInt())
                    rawLevel is String -> {
                        val normalized = rawLevel.trim().lowercase(Locale.US)
                        val numeric = normalized.toIntOrNull()
                        when {
                            numeric != null -> systemControlExecutor.setVolume("set", numeric)
                            normalized in setOf("up", "increase", "louder") ->
                                systemControlExecutor.setVolume("up")
                            normalized in setOf("down", "decrease", "lower") ->
                                systemControlExecutor.setVolume("down")
                            normalized in setOf("mute", "silent") ->
                                systemControlExecutor.setVolume("mute")
                            normalized == "unmute" ->
                                systemControlExecutor.setVolume("unmute")
                            else -> systemControlExecutor.setVolume("set", 50)
                        }
                    }
                    else -> systemControlExecutor.setVolume("set", 50)
                }
                ToolExecutionResult(
                    commandResult = toolResultToCommandResult(result, latencyMs),
                    shouldAutoCloseOverlay = false
                )
            }

            "set_brightness" -> {
                val level = args.optInt("level", 50).coerceIn(0, 100)
                val result = systemControlExecutor.setBrightness(level)
                ToolExecutionResult(
                    commandResult = toolResultToCommandResult(result, latencyMs),
                    shouldAutoCloseOverlay = false
                )
            }

            "set_alarm" -> {
                val hour = args.optInt("hour", 7).coerceIn(0, 23)
                val minute = args.optInt("minute", 0).coerceIn(0, 59)
                val label = args.optString("label", "Hey iQ Alarm").trim().ifBlank { "Hey iQ Alarm" }
                val outcome = systemControlExecutor.setAlarm(hour24 = hour, minute = minute, label = label)
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, latencyMs),
                    shouldAutoCloseOverlay = false
                )
            }

            "set_timer" -> {
                val seconds = args.optInt("seconds", 60).coerceAtLeast(1)
                val label = args.optString("label", "Hey iQ Timer").trim().ifBlank { "Hey iQ Timer" }
                val outcome = systemControlExecutor.setTimer(seconds = seconds, label = label)
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, latencyMs),
                    shouldAutoCloseOverlay = false
                )
            }

            "set_dnd" -> {
                val enabled = args.optBoolean("enabled", true)
                val outcome = systemControlExecutor.setDoNotDisturb(enabled)
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, latencyMs),
                    shouldAutoCloseOverlay = false
                )
            }

            "set_flashlight" -> {
                val enabled = args.optBoolean("enabled", true)
                val outcome = systemControlExecutor.setFlashlight(enabled)
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, latencyMs),
                    shouldAutoCloseOverlay = false
                )
            }

            "open_settings" -> {
                val section = args.optString("section", "main").trim()
                val result = systemControlExecutor.openSettings(section)
                ToolExecutionResult(
                    commandResult = toolResultToCommandResult(result, latencyMs),
                    shouldAutoCloseOverlay = result.success
                )
            }

            "device_health", "get_device_health" -> {
                val snap = thermalBatteryMonitor.thermalState.value
                val tempC = snap.temperatureCelsius.toInt()
                val healthSummary = if (snap.isAlertTriggered) {
                    "Your phone is warm at $tempC°C with ${snap.batteryLevelPercent}% battery."
                } else {
                    "Your phone is cool at $tempC°C with ${snap.batteryLevelPercent}% battery."
                }
                ToolExecutionResult(
                    commandResult = CommandResult.LocalExecuted(
                        summary = healthSummary,
                        tier = ExecutionTier.STANDARD_API,
                        latencyMs = latencyMs
                    ),
                    shouldAutoCloseOverlay = false
                )
            }

            else -> {
                ToolExecutionResult(
                    commandResult = CommandResult.Error("I couldn't run that offline command."),
                    shouldAutoCloseOverlay = false
                )
            }
        }
    }

    private fun toolResultToCommandResult(
        result: ToolResult,
        latencyMs: Long
    ): CommandResult {
        return when {
            result.success -> CommandResult.LocalExecuted(
                summary = cleanReplyText(result.message),
                tier = ExecutionTier.STANDARD_API,
                latencyMs = latencyMs
            )
            !result.missingPermission.isNullOrBlank() -> CommandResult.NeedsPermission(
                reason = cleanReplyText(result.message),
                settingsAction = result.missingPermission
            )
            else -> CommandResult.Error(cleanReplyText(result.message))
        }
    }

    private fun outcomeToCommandResult(
        outcome: HardwareExecutionOutcome,
        latencyMs: Long
    ): CommandResult {
        return when {
            outcome.success -> CommandResult.LocalExecuted(
                summary = cleanReplyText(outcome.message),
                tier = outcome.tier,
                latencyMs = latencyMs
            )
            !outcome.missingPermission.isNullOrBlank() -> CommandResult.NeedsPermission(
                reason = cleanReplyText(outcome.message),
                settingsAction = outcome.missingPermission
            )
            else -> CommandResult.Error(cleanReplyText(outcome.message))
        }
    }

    private fun buildChatMlPrompt(userText: String): String {
        val thermal = thermalBatteryMonitor.thermalState.value
        val tempC = thermal.temperatureCelsius.toInt()
        val apps = systemControlExecutor.getInstalledAppNames(limit = 16).joinToString(", ")

        val systemPrompt =
            "You are Hey iQ. Reply in 1 short sentence, or output JSON tool: " +
                "open_app, set_volume, set_brightness, set_dnd, set_flashlight, set_alarm, " +
                "set_timer, open_settings, device_health, get_weather. " +
                "Battery ${thermal.batteryLevelPercent}%, ${tempC}°C." +
                if (apps.isNotEmpty()) " Apps: $apps." else ""

        return "<|im_start|>system\n$systemPrompt<|im_end|>\n<|im_start|>user\n$userText<|im_end|>\n<|im_start|>assistant\n"
    }

    private fun sanitizeModelOutput(raw: String): String {
        return raw
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .replace("<|im_start|>", "")
            .replace(Regex("```(?:json)?", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .replace("\\n", " ")
            .trim()
    }

    private fun extractReplyFromJson(json: JSONObject): String {
        for (key in REPLY_KEYS) {
            if (!json.has(key) || json.isNull(key)) continue
            val value = cleanReplyText(json.optString(key, ""))
            if (value.isNotEmpty()) {
                return value
            }
        }
        return ""
    }

    private fun isValidSpokenReply(reply: String): Boolean {
        val trimmed = reply.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed == "}" || trimmed == "{" || trimmed == "{}") return false
        if (trimmed.startsWith("{") || (trimmed.endsWith("}") && trimmed.contains("\":"))) return false
        return trimmed.count { it.isLetterOrDigit() } >= 2
    }

    private fun cleanReplyText(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace("\\n", " ")
            .replace("\n", " ")
            .replace("\r", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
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

        private val ACTION_TOOLS = setOf(
            "open_app",
            "set_volume",
            "set_brightness",
            "set_alarm",
            "set_timer",
            "set_dnd",
            "set_flashlight",
            "open_settings",
            "device_health",
            "get_device_health",
            "get_weather"
        )

        private val REPLY_KEYS = listOf("reply", "answer", "response", "message", "text")
    }
}
