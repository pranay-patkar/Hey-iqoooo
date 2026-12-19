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

        Log.d(LOG_TAG, "User='$userText' | Raw='$rawOutput'")

        val cleanedRaw = sanitizeModelOutput(rawOutput)
        val jsonText = extractFirstJsonObject(cleanedRaw)

        if (jsonText != null) {
            val parsed = runCatching { JSONObject(jsonText) }.getOrNull()
            if (parsed != null) {
                val tool = parsed.optString("tool", "reply").trim().lowercase(Locale.US)
                val llmReply = extractReplyFromJson(parsed)
                Log.d(LOG_TAG, "Parsed tool='$tool' reply='$llmReply' json=$jsonText")

                // If it's a device action / weather / health tool, execute it directly.
                if (tool in ACTION_TOOLS) {
                    return executeTool(tool, parsed, llmReply, latencyMs)
                }

                // For "reply" (or unknown tool), only accept if it's meaningful, non-garbage text.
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

                Log.w(LOG_TAG, "Discarding invalid/empty JSON reply='$llmReply' — running plain-text fallback")
            }
        } else {
            // Qwen chose to answer directly in 1 short sentence without JSON.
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
            Log.w(LOG_TAG, "Discarding garbage direct output='$directReply' — running plain-text fallback")
        }

        // Plain-text Q&A retry with ZERO JSON instructions so questions always get a real answer.
        val fallbackReply = generatePlainTextFallback(userText)
        val totalLatencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        return ToolExecutionResult(
            commandResult = CommandResult.LocalExecuted(
                summary = fallbackReply,
                tier = ExecutionTier.STANDARD_API,
                latencyMs = totalLatencyMs
            ),
            shouldAutoCloseOverlay = false
        )
    }

    private suspend fun executeTool(
        tool: String,
        args: JSONObject,
        llmReply: String,
        latencyMs: Long
    ): ToolExecutionResult {
        return when (tool) {
            "open_app" -> {
                val appName = args.optString("app", "").trim()
                val outcome = systemControlExecutor.openApp(appName)
                val replyText = if (outcome.success) {
                    if (isValidSpokenReply(llmReply)) llmReply else outcome.message
                } else {
                    outcome.message
                }
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs),
                    shouldAutoCloseOverlay = outcome.success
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
                val replyText = if (outcome.success && isValidSpokenReply(llmReply)) llmReply else outcome.message
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs),
                    shouldAutoCloseOverlay = false
                )
            }

            "set_alarm" -> {
                val hour = args.optInt("hour", 7).coerceIn(0, 23)
                val minute = args.optInt("minute", 0).coerceIn(0, 59)
                val outcome = systemControlExecutor.setAlarm(hour24 = hour, minute = minute)
                val replyText = if (outcome.success && isValidSpokenReply(llmReply)) llmReply else outcome.message
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs),
                    shouldAutoCloseOverlay = false
                )
            }

            "set_dnd" -> {
                val enabled = args.optBoolean("enabled", true)
                val outcome = systemControlExecutor.setDoNotDisturb(enabled)
                val replyText = if (outcome.success && isValidSpokenReply(llmReply)) llmReply else outcome.message
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs),
                    shouldAutoCloseOverlay = false
                )
            }

            "set_flashlight" -> {
                val enabled = args.optBoolean("enabled", true)
                val outcome = systemControlExecutor.setFlashlight(enabled)
                val replyText = if (outcome.success && isValidSpokenReply(llmReply)) llmReply else outcome.message
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs),
                    shouldAutoCloseOverlay = false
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
                val replyText = if (outcome.success && isValidSpokenReply(llmReply)) llmReply else outcome.message
                ToolExecutionResult(
                    commandResult = outcomeToCommandResult(outcome, replyText, latencyMs),
                    shouldAutoCloseOverlay = outcome.success
                )
            }

            "device_health" -> {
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
                    commandResult = CommandResult.LocalExecuted(
                        summary = if (isValidSpokenReply(llmReply)) llmReply else "I'm ready to help.",
                        tier = ExecutionTier.STANDARD_API,
                        latencyMs = latencyMs
                    ),
                    shouldAutoCloseOverlay = false
                )
            }
        }
    }

    private suspend fun generatePlainTextFallback(userText: String): String {
        val plainPrompt =
            "<|im_start|>system\nYou are Hey iQ, a helpful offline assistant. Answer the user's question accurately in 1 short, clear sentence.<|im_end|>\n" +
                "<|im_start|>user\n$userText<|im_end|>\n" +
                "<|im_start|>assistant\n"

        val fallbackGen = llmEngine.generate(plainPrompt)
        val rawFallback = fallbackGen.getOrElse { err ->
            Log.e(LOG_TAG, "Plain-text fallback LLM failed for '$userText'", err)
            return "Sorry, I couldn't answer that right now."
        }

        Log.d(LOG_TAG, "Fallback User='$userText' | Raw='$rawFallback'")
        val cleaned = cleanReplyText(sanitizeModelOutput(rawFallback))
        return if (isValidSpokenReply(cleaned)) {
            cleaned
        } else {
            "Sorry, I couldn't answer that right now."
        }
    }

    private fun outcomeToCommandResult(
        outcome: HardwareExecutionOutcome,
        replyText: String,
        latencyMs: Long
    ): CommandResult {
        return when {
            outcome.success -> CommandResult.LocalExecuted(
                summary = cleanReplyText(replyText),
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
You are Hey iQ, a fast Android assistant.
If the user wants a device action, output one JSON line using one of these tools: open_app, set_volume, set_alarm, set_dnd, set_flashlight, open_settings, device_health, get_weather.
Otherwise, output {"tool":"reply","reply":"<short clear answer>"} OR just answer directly in 1 short sentence.

Examples:
open youtube -> {"tool":"open_app","app":"YouTube","reply":"Opening YouTube."}
what is today's weather -> {"tool":"get_weather","city":"","reply":"Checking the weather."}
what is 2+2 -> {"tool":"reply","reply":"2 plus 2 is 4."}
how hot is my phone -> {"tool":"device_health","reply":"Checking phone health."}

Installed Apps: $appsListText
Device: Battery ${thermal.batteryLevelPercent}% ($chargingLabel), Temp ${tempC}°C ($thermalStatus)
Time: $nowText
        """.trimIndent()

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
        if (trimmed.startsWith("{") || trimmed.endsWith("}") && trimmed.contains("\":")) return false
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
            "set_alarm",
            "set_dnd",
            "set_flashlight",
            "open_settings",
            "device_health",
            "get_weather"
        )

        private val REPLY_KEYS = listOf("reply", "answer", "response", "message", "text")
    }
}
