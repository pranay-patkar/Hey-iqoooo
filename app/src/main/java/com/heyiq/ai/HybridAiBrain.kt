package com.heyiq.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.heyiq.BuildConfig
import com.heyiq.hardware.ExecutionTier
import com.heyiq.hardware.HardwareExecutionOutcome
import com.heyiq.hardware.SystemControlExecutor
import com.heyiq.hardware.ThermalBatteryMonitor
import com.heyiq.hardware.ToolResult
import com.heyiq.router.CommandResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Universal Hybrid AI Brain:
 * 1. Fast Online Mode (~0.8–1.5s): Gemini 2.5 Flash REST with structured functionDeclarations
 *    whenever internet is available and a build-time key is bundled.
 * 2. Fast Offline Fallback Mode: Speed-optimized local Qwen 2.5 0.5B Instruct (LocalToolAgent).
 */
class HybridAiBrain(
    private val appContext: Context,
    private val localToolAgent: LocalToolAgent,
    private val systemControlExecutor: SystemControlExecutor,
    private val thermalBatteryMonitor: ThermalBatteryMonitor
) {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    suspend fun process(rawUserText: String): ToolExecutionResult {
        val userText = rawUserText.trim()
        if (userText.isEmpty()) {
            return ToolExecutionResult(
                commandResult = CommandResult.Error("Please say or type a command.")
            )
        }

        val apiKey = BuildConfig.LLM_API_KEY.trim()
        if (apiKey.isNotBlank() && isNetworkAvailable()) {
            val onlineResult = tryGeminiOnline(userText, apiKey)
            if (onlineResult != null) {
                return onlineResult
            }
            Log.w(LOG_TAG, "Online brain unavailable — falling back seamlessly to local Qwen agent")
        }

        return localToolAgent.process(userText)
    }

    private suspend fun tryGeminiOnline(
        userText: String,
        apiKey: String
    ): ToolExecutionResult? {
        val startMs = System.currentTimeMillis()
        val responseJson = withContext(Dispatchers.IO) {
            runCatching {
                val payload = buildGeminiRequestBody(userText)
                val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
                val url = "$GEMINI_ENDPOINT?key=$encodedKey"
                val request = Request.Builder()
                    .url(url)
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val bodyStr = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        Log.w(LOG_TAG, "Gemini HTTP ${response.code}: ${bodyStr.take(240)}")
                        return@runCatching null
                    }
                    JSONObject(bodyStr)
                }
            }.getOrElse { err ->
                Log.w(LOG_TAG, "Gemini request failed: ${err.javaClass.simpleName}: ${err.localizedMessage}")
                null
            }
        } ?: return null

        val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val candidates = responseJson.optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null

        val parts = candidates.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: return null

        val textParts = mutableListOf<String>()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val functionCall = part.optJSONObject("functionCall")
            if (functionCall != null) {
                val toolName = functionCall.optString("name", "").trim()
                val args = functionCall.optJSONObject("args") ?: JSONObject()
                Log.d(LOG_TAG, "Gemini functionCall '$toolName' args=$args (${elapsedMs}ms)")
                return executeGeminiTool(toolName, args, elapsedMs)
            }
            val text = part.optString("text", "")
            if (text.isNotBlank()) {
                textParts.add(text)
            }
        }

        val combinedText = cleanSpokenText(textParts.joinToString(" "))
        if (combinedText.isNotEmpty()) {
            Log.d(LOG_TAG, "Gemini text reply (${elapsedMs}ms): '$combinedText'")
            return ToolExecutionResult(
                commandResult = CommandResult.LocalExecuted(
                    summary = combinedText,
                    tier = ExecutionTier.STANDARD_API,
                    latencyMs = elapsedMs
                ),
                shouldAutoCloseOverlay = false
            )
        }

        return null
    }

    private suspend fun executeGeminiTool(
        name: String,
        args: JSONObject,
        latencyMs: Long
    ): ToolExecutionResult {
        return when (name) {
            "open_app" -> {
                val appName = args.optString("app_name", "").trim()
                val result = systemControlExecutor.openApp(appName)
                ToolExecutionResult(
                    commandResult = toolResultToCommandResult(result, latencyMs),
                    shouldAutoCloseOverlay = result.success
                )
            }

            "set_volume" -> {
                val action = args.optString("action", "set").trim()
                val level = if (args.has("level") && !args.isNull("level")) {
                    args.optInt("level", 50).coerceIn(0, 100)
                } else {
                    null
                }
                val result = systemControlExecutor.setVolume(action = action, level = level)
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

            "open_settings" -> {
                val section = args.optString("section", "main").trim()
                val result = systemControlExecutor.openSettings(section)
                ToolExecutionResult(
                    commandResult = toolResultToCommandResult(result, latencyMs),
                    shouldAutoCloseOverlay = result.success
                )
            }

            "get_device_health" -> {
                val snap = thermalBatteryMonitor.thermalState.value
                val tempC = snap.temperatureCelsius.toInt()
                val chargingText = if (snap.isCharging) "and charging" else "not charging"
                val statusWord = if (snap.isAlertTriggered) "warm" else "cool"
                val summary = "Your phone is $statusWord at $tempC°C with ${snap.batteryLevelPercent}% battery, $chargingText."
                ToolExecutionResult(
                    commandResult = CommandResult.LocalExecuted(
                        summary = summary,
                        tier = ExecutionTier.STANDARD_API,
                        latencyMs = latencyMs
                    ),
                    shouldAutoCloseOverlay = false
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

            else -> {
                Log.w(LOG_TAG, "Unhandled Gemini functionCall '$name'")
                ToolExecutionResult(
                    commandResult = CommandResult.Error("I couldn't run that action on this device."),
                    shouldAutoCloseOverlay = false
                )
            }
        }
    }

    private fun buildGeminiRequestBody(userText: String): JSONObject {
        val installedApps = systemControlExecutor.getInstalledAppNames(limit = 40)
        val appsList = if (installedApps.isEmpty()) "None listed" else installedApps.joinToString(", ")
        val thermal = thermalBatteryMonitor.thermalState.value
        val tempC = thermal.temperatureCelsius.toInt()
        val chargingLabel = if (thermal.isCharging) "charging" else "not charging"
        val nowText = SimpleDateFormat("h:mm a, EEEE, MMM d, yyyy", Locale.getDefault()).format(Date())

        val systemText = buildString {
            append("You are Hey iQ, a smart, concise universal Android OS assistant. ")
            append("Answer general knowledge, math, coding, or everyday questions naturally in 1–2 short spoken sentences using your own intelligence. ")
            append("Whenever the user asks to open an app, change a phone setting, check device health, or check live weather, ALWAYS invoke the matching tool function instead of pretending you did it.\n")
            append("Current time: ").append(nowText).append("\n")
            append("Battery: ").append(thermal.batteryLevelPercent).append("% (").append(chargingLabel).append(")\n")
            append("Device temperature: ").append(tempC).append("°C\n")
            append("Installed apps: ").append(appsList)
        }

        return JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemText))
                )
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", userText)))
                )
            )
            put(
                "tools",
                JSONArray().put(
                    JSONObject().put("functionDeclarations", buildToolDeclarations())
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.3)
                    .put("maxOutputTokens", 160)
            )
        }
    }

    private fun buildToolDeclarations(): JSONArray {
        return JSONArray().apply {
            put(
                functionDecl(
                    name = "open_app",
                    description = "Launch an installed Android app on the user's phone.",
                    properties = JSONObject().put(
                        "app_name",
                        stringProp("Name of the app to open, matching installed apps when possible.")
                    ),
                    required = listOf("app_name")
                )
            )
            put(
                functionDecl(
                    name = "set_volume",
                    description = "Change or mute the phone's media volume.",
                    properties = JSONObject()
                        .put(
                            "action",
                            stringEnumProp(
                                "Volume adjustment action.",
                                listOf("set", "up", "down", "mute", "unmute")
                            )
                        )
                        .put(
                            "level",
                            intProp("Target media volume percentage from 0 to 100 when action is 'set'.")
                        ),
                    required = listOf("action")
                )
            )
            put(
                functionDecl(
                    name = "set_brightness",
                    description = "Set the screen brightness level.",
                    properties = JSONObject().put(
                        "level",
                        intProp("Brightness percentage from 0 to 100.")
                    ),
                    required = listOf("level")
                )
            )
            put(
                functionDecl(
                    name = "set_dnd",
                    description = "Turn Do Not Disturb mode on or off.",
                    properties = JSONObject().put(
                        "enabled",
                        boolProp("True to enable Do Not Disturb, false to disable it.")
                    ),
                    required = listOf("enabled")
                )
            )
            put(
                functionDecl(
                    name = "set_flashlight",
                    description = "Turn the camera flashlight torch on or off.",
                    properties = JSONObject().put(
                        "enabled",
                        boolProp("True to turn flashlight on, false to turn it off.")
                    ),
                    required = listOf("enabled")
                )
            )
            put(
                functionDecl(
                    name = "set_alarm",
                    description = "Set an alarm using 24-hour time.",
                    properties = JSONObject()
                        .put("hour", intProp("Hour in 24-hour format (0 to 23)."))
                        .put("minute", intProp("Minute (0 to 59)."))
                        .put("label", stringProp("Optional short label for the alarm.")),
                    required = listOf("hour", "minute")
                )
            )
            put(
                functionDecl(
                    name = "set_timer",
                    description = "Start a countdown timer.",
                    properties = JSONObject()
                        .put("seconds", intProp("Timer duration in seconds."))
                        .put("label", stringProp("Optional short label for the timer.")),
                    required = listOf("seconds")
                )
            )
            put(
                functionDecl(
                    name = "open_settings",
                    description = "Open a specific Android Settings page.",
                    properties = JSONObject().put(
                        "section",
                        stringEnumProp(
                            "Settings section to open.",
                            listOf("wifi", "bluetooth", "display", "sound", "battery", "location", "main")
                        )
                    ),
                    required = listOf("section")
                )
            )
            put(
                functionDecl(
                    name = "get_device_health",
                    description = "Get live phone battery percentage, charging state, and temperature.",
                    properties = JSONObject(),
                    required = emptyList()
                )
            )
            put(
                functionDecl(
                    name = "get_weather",
                    description = "Fetch live weather conditions for a city or the user's current location.",
                    properties = JSONObject().put(
                        "city",
                        stringProp("City name, or empty string for current location.")
                    ),
                    required = emptyList()
                )
            )
        }
    }

    private fun functionDecl(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String>
    ): JSONObject {
        val parameters = JSONObject()
            .put("type", "OBJECT")
            .put("properties", properties)
        if (required.isNotEmpty()) {
            parameters.put("required", JSONArray(required))
        }
        return JSONObject()
            .put("name", name)
            .put("description", description)
            .put("parameters", parameters)
    }

    private fun stringProp(description: String): JSONObject =
        JSONObject().put("type", "STRING").put("description", description)

    private fun stringEnumProp(description: String, values: List<String>): JSONObject =
        JSONObject()
            .put("type", "STRING")
            .put("description", description)
            .put("enum", JSONArray(values))

    private fun intProp(description: String): JSONObject =
        JSONObject().put("type", "INTEGER").put("description", description)

    private fun boolProp(description: String): JSONObject =
        JSONObject().put("type", "BOOLEAN").put("description", description)

    private fun toolResultToCommandResult(result: ToolResult, latencyMs: Long): CommandResult {
        return when {
            result.success -> CommandResult.LocalExecuted(
                summary = cleanSpokenText(result.message),
                tier = ExecutionTier.STANDARD_API,
                latencyMs = latencyMs
            )
            !result.missingPermission.isNullOrBlank() -> CommandResult.NeedsPermission(
                reason = cleanSpokenText(result.message),
                settingsAction = result.missingPermission
            )
            else -> CommandResult.Error(cleanSpokenText(result.message))
        }
    }

    private fun outcomeToCommandResult(outcome: HardwareExecutionOutcome, latencyMs: Long): CommandResult {
        return when {
            outcome.success -> CommandResult.LocalExecuted(
                summary = cleanSpokenText(outcome.message),
                tier = outcome.tier,
                latencyMs = latencyMs
            )
            !outcome.missingPermission.isNullOrBlank() -> CommandResult.NeedsPermission(
                reason = cleanSpokenText(outcome.message),
                settingsAction = outcome.missingPermission
            )
            else -> CommandResult.Error(cleanSpokenText(outcome.message))
        }
    }

    private fun isNetworkAvailable(): Boolean {
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching true
            val network = cm.activeNetwork ?: return@runCatching false
            val capabilities = cm.getNetworkCapabilities(network) ?: return@runCatching false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun cleanSpokenText(raw: String): String {
        return raw
            .replace(Regex("[*_`#]+"), "")
            .replace("\\n", " ")
            .replace("\n", " ")
            .replace("\r", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    companion object {
        private const val LOG_TAG = "HeyIQ_Brain"
        private const val GEMINI_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
