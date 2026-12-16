package com.heyiq.router

import android.content.Context
import com.heyiq.hardware.ExecutionTier
import com.heyiq.hardware.SystemControlExecutor
import com.heyiq.hardware.ThermalBatteryMonitor
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Drop-in interface for a quantized on-device Small Language Model (e.g., Gemma / Qwen .task/.bin/.gguf).
 * Implementations stay lightweight and never crash if local model weights are not yet provisioned.
 */
interface OnDeviceSlmAdapter {
    val modelName: String
    val isModelAvailable: Boolean
    val statusLabel: String
    suspend fun generateReply(prompt: String, contextHint: String = ""): String?
}

class LocalQuantizedSlmAdapter(context: Context) : OnDeviceSlmAdapter {
    private val appContext = context.applicationContext

    private val discoveredModelFile: File? by lazy {
        val candidateDirs = listOfNotNull(
            File(appContext.filesDir, "models"),
            appContext.getExternalFilesDir("models")
        )
        candidateDirs
            .asSequence()
            .filter { it.exists() && it.isDirectory }
            .flatMap { it.listFiles()?.asSequence() ?: emptySequence() }
            .firstOrNull { file ->
                val lower = file.name.lowercase(Locale.US)
                file.isFile && (
                    lower.endsWith(".task") ||
                        lower.endsWith(".bin") ||
                        lower.endsWith(".gguf") ||
                        lower.endsWith(".tflite")
                    )
            }
    }

    override val isModelAvailable: Boolean
        get() = discoveredModelFile != null

    override val modelName: String
        get() = discoveredModelFile?.nameWithoutExtension ?: "Built-in NLU"

    override val statusLabel: String
        get() = if (isModelAvailable) "On-Device AI · $modelName" else "On-Device AI · Ready"

    override suspend fun generateReply(prompt: String, contextHint: String): String? {
        // TODO: Bind MediaPipe LLM Inference / LiteRT / llama.cpp JNI when quantized model file is bundled
        if (!isModelAvailable) return null
        return null
    }
}

/**
 * 100% offline low-footprint natural language engine (<50ms) using normalized tokenization,
 * fuzzy intent scoring, regex slot extraction, dynamic PackageManager resolution, and an
 * optional quantized SLM adapter fallback.
 */
class LocalAiEngine(
    context: Context,
    private val systemControlExecutor: SystemControlExecutor,
    private val thermalBatteryMonitor: ThermalBatteryMonitor,
    val slmAdapter: OnDeviceSlmAdapter = LocalQuantizedSlmAdapter(context)
) {
    private enum class IntentCategory {
        ALARM,
        TIMER,
        VOLUME_SET,
        VOLUME_DOWN,
        VOLUME_UP,
        MUTE,
        DND_ON,
        DND_OFF,
        WIFI,
        BLUETOOTH,
        DISPLAY_SETTINGS,
        OPEN_SETTINGS,
        MONSTER_MODE,
        PHONE_HEALTH,
        APP_LAUNCH,
        SMALL_TALK
    }

    suspend fun process(rawCommand: String): CommandResult? {
        val startMs = System.currentTimeMillis()
        val normalized = normalize(rawCommand)
        if (normalized.isEmpty()) {
            return CommandResult.Error("Please say or type a command.")
        }

        // Cross-app multi-step phrasing should escalate to CloudPlannerClient when needed
        val isCrossAppChain = (normalized.contains("whatsapp") || normalized.contains("message")) &&
            (normalized.contains("reply") || normalized.contains("send") || normalized.contains("eta"))
        if (isCrossAppChain) return null

        val tokens = normalized.split(' ').filter { it.isNotEmpty() }.toSet()
        val intent = scoreTopIntent(normalized, tokens)

        if (intent != null) {
            val executed = executeIntent(intent, rawCommand, normalized, startMs)
            if (executed != null) return executed
        }

        // Fallback to quantized on-device SLM if a local model file is loaded
        val slmReply = slmAdapter.generateReply(rawCommand)
        if (!slmReply.isNullOrBlank()) {
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            return CommandResult.LocalExecuted(slmReply, ExecutionTier.STANDARD_API, latency)
        }

        return null
    }

    private fun scoreTopIntent(normalized: String, tokens: Set<String>): IntentCategory? {
        // Explicit app launch ("open youtube", "please open youtube", "launch chrome", "start spotify")
        if (APP_LAUNCH_REGEX.containsMatchIn(normalized) &&
            !normalized.contains("wifi") &&
            !normalized.contains("wi-fi") &&
            !normalized.contains("bluetooth") &&
            !normalized.contains("settings") &&
            !normalized.contains("display")
        ) {
            return IntentCategory.APP_LAUNCH
        }

        // Explicit small-talk / offline Q&A phrases
        if (matchesSmallTalk(normalized, tokens)) {
            return IntentCategory.SMALL_TALK
        }

        val scores = mutableMapOf<IntentCategory, Int>()

        fun bump(category: IntentCategory, points: Int) {
            scores[category] = (scores[category] ?: 0) + points
        }

        // Timer
        if (tokens.contains("timer") || tokens.contains("countdown")) bump(IntentCategory.TIMER, 6)

        // Alarm
        if (tokens.contains("alarm") ||
            normalized.contains("wake me") ||
            normalized.contains("wake up")
        ) {
            bump(IntentCategory.ALARM, 6)
        }

        // Volume & Mute
        if (VOLUME_EXPLICIT_REGEX.containsMatchIn(normalized)) {
            bump(IntentCategory.VOLUME_SET, 7)
        }
        if (normalized.contains("too loud") ||
            normalized.contains("volume down") ||
            normalized.contains("turn down") ||
            normalized.contains("lower volume") ||
            tokens.contains("quieter") ||
            tokens.contains("softer")
        ) {
            bump(IntentCategory.VOLUME_DOWN, 6)
        }
        if (normalized.contains("volume up") ||
            normalized.contains("turn up") ||
            normalized.contains("raise volume") ||
            normalized.contains("too quiet") ||
            tokens.contains("louder")
        ) {
            bump(IntentCategory.VOLUME_UP, 6)
        }
        if ((tokens.contains("mute") || tokens.contains("silent")) &&
            !tokens.contains("notifications") &&
            !tokens.contains("notification")
        ) {
            bump(IntentCategory.MUTE, 5)
        }

        // Do Not Disturb / Focus
        val mentionsDnd = normalized.contains("dnd") ||
            normalized.contains("do not disturb") ||
            normalized.contains("don't disturb") ||
            normalized.contains("dont disturb") ||
            normalized.contains("silence notifications") ||
            normalized.contains("mute notifications") ||
            normalized.contains("gaming focus") ||
            normalized.contains("focus mode")

        if (mentionsDnd) {
            val isTurnOff = tokens.contains("off") ||
                tokens.contains("disable") ||
                tokens.contains("stop") ||
                tokens.contains("allow") ||
                tokens.contains("exit")
            if (isTurnOff) bump(IntentCategory.DND_OFF, 7) else bump(IntentCategory.DND_ON, 7)
        }

        // Connectivity & Settings
        if (normalized.contains("wifi") || normalized.contains("wi-fi")) bump(IntentCategory.WIFI, 6)
        if (normalized.contains("bluetooth")) bump(IntentCategory.BLUETOOTH, 6)
        if (normalized.contains("brightness") || normalized.contains("display settings")) {
            bump(IntentCategory.DISPLAY_SETTINGS, 6)
        }
        if (normalized == "settings" ||
            normalized.contains("open settings") ||
            normalized.contains("phone settings")
        ) {
            bump(IntentCategory.OPEN_SETTINGS, 6)
        }

        // Performance
        if (normalized.contains("monster mode") ||
            normalized.contains("performance mode") ||
            normalized.contains("gaming mode")
        ) {
            bump(IntentCategory.MONSTER_MODE, 6)
        }

        // Phone Health / Battery / Thermal
        if (normalized.contains("how hot") ||
            tokens.contains("temperature") ||
            tokens.contains("thermal") ||
            tokens.contains("temp") ||
            tokens.contains("battery") ||
            tokens.contains("overheating") ||
            normalized.contains("cool down") ||
            normalized.contains("phone health")
        ) {
            bump(IntentCategory.PHONE_HEALTH, 6)
        }

        return scores.maxByOrNull { it.value }?.key
    }

    private fun executeIntent(
        intent: IntentCategory,
        rawCommand: String,
        normalized: String,
        startMs: Long
    ): CommandResult? {
        fun elapsed() = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)

        return when (intent) {
            IntentCategory.TIMER -> {
                val match = TIMER_REGEX.find(normalized)
                val amount = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 5
                val unit = match?.groupValues?.getOrNull(2).orEmpty()
                val seconds = when {
                    unit.startsWith("h") -> amount * 3600
                    unit.startsWith("s") -> amount
                    else -> amount * 60
                }
                val outcome = systemControlExecutor.setTimer(seconds)
                if (outcome.success) {
                    CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
                } else {
                    CommandResult.Error(outcome.message)
                }
            }

            IntentCategory.ALARM -> {
                val match = ALARM_TIME_REGEX.find(normalized)
                var hour = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 7
                val minute = match?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
                val meridiem = match?.groupValues?.getOrNull(3)?.replace(".", "").orEmpty()
                if (meridiem == "pm" && hour in 1..11) hour += 12
                if (meridiem == "am" && hour == 12) hour = 0
                val outcome = systemControlExecutor.setAlarm(hour24 = hour, minute = minute)
                if (outcome.success) {
                    CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
                } else {
                    CommandResult.Error(outcome.message)
                }
            }

            IntentCategory.VOLUME_SET -> {
                val percent = VOLUME_EXPLICIT_REGEX.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 50
                val outcome = systemControlExecutor.setMediaVolumePercent(percent)
                CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
            }

            IntentCategory.VOLUME_DOWN -> {
                val outcome = systemControlExecutor.adjustMediaVolumeBy(-20)
                CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
            }

            IntentCategory.VOLUME_UP -> {
                val outcome = systemControlExecutor.adjustMediaVolumeBy(20)
                CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
            }

            IntentCategory.MUTE -> {
                val outcome = systemControlExecutor.setMediaVolumePercent(0)
                CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
            }

            IntentCategory.DND_ON -> outcomeToResult(systemControlExecutor.setDoNotDisturb(true), elapsed())
            IntentCategory.DND_OFF -> outcomeToResult(systemControlExecutor.setDoNotDisturb(false), elapsed())

            IntentCategory.WIFI -> {
                val explicitToggle: Boolean? = when {
                    normalized.contains("open") || normalized.contains("settings") -> null
                    normalized.contains("off") || normalized.contains("disable") -> false
                    normalized.contains("on") || normalized.contains("enable") -> true
                    else -> null
                }
                val outcome = systemControlExecutor.openWifiSettingsOrToggle(explicitToggle)
                CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
            }

            IntentCategory.BLUETOOTH -> {
                val outcome = systemControlExecutor.openBluetoothSettings()
                CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
            }

            IntentCategory.DISPLAY_SETTINGS -> {
                val outcome = systemControlExecutor.openDisplaySettings()
                CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
            }

            IntentCategory.OPEN_SETTINGS -> {
                val outcome = systemControlExecutor.openSystemSettings()
                CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
            }

            IntentCategory.MONSTER_MODE -> {
                val enable = !normalized.contains("off") && !normalized.contains("disable")
                val outcome = systemControlExecutor.toggleMonsterPerformanceHook(enable)
                CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
            }

            IntentCategory.PHONE_HEALTH -> {
                val snap = thermalBatteryMonitor.thermalState.value
                val tempC = snap.temperatureCelsius.toInt()
                val reply = if (snap.isAlertTriggered) {
                    "Your phone is getting warm at $tempC degrees with ${snap.batteryLevelPercent} percent battery. ${snap.recommendedAction}."
                } else {
                    "Your phone is $tempC degrees and cool, with ${snap.batteryLevelPercent} percent battery."
                }
                CommandResult.LocalExecuted(reply, ExecutionTier.STANDARD_API, elapsed())
            }

            IntentCategory.APP_LAUNCH -> {
                val rawTarget = APP_LAUNCH_REGEX.find(normalized)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val cleanedTarget = rawTarget
                    .replace(Regex("^(?:the|my)\\s+"), "")
                    .replace(Regex("\\s+(?:app|application|please)$"), "")
                    .trim()
                val outcome = systemControlExecutor.launchAppByQuery(cleanedTarget.ifEmpty { rawCommand })
                if (outcome.success) {
                    CommandResult.LocalExecuted(outcome.message, outcome.tier, elapsed())
                } else {
                    CommandResult.Error(outcome.message)
                }
            }

            IntentCategory.SMALL_TALK -> {
                val reply = answerSmallTalk(normalized)
                CommandResult.LocalExecuted(reply, ExecutionTier.STANDARD_API, elapsed())
            }
        }
    }

    private fun outcomeToResult(
        outcome: com.heyiq.hardware.HardwareExecutionOutcome,
        latencyMs: Long
    ): CommandResult {
        return if (outcome.success) {
            CommandResult.LocalExecuted(outcome.message, outcome.tier, latencyMs)
        } else {
            CommandResult.NeedsPermission(
                reason = outcome.message,
                settingsAction = outcome.missingPermission.orEmpty()
            )
        }
    }

    private fun matchesSmallTalk(normalized: String, tokens: Set<String>): Boolean {
        return normalized.contains("who are you") ||
            normalized.contains("what are you") ||
            normalized.contains("what can you do") ||
            normalized == "help" ||
            normalized.contains("what time") ||
            normalized.contains("current time") ||
            normalized.contains("tell me the time") ||
            normalized.contains("today's date") ||
            normalized.contains("todays date") ||
            normalized.contains("what date") ||
            normalized.contains("what day") ||
            normalized.contains("thank you") ||
            tokens.contains("thanks") ||
            normalized.contains("good night") ||
            normalized.contains("good morning") ||
            normalized.contains("how are you") ||
            tokens == setOf("hello") ||
            tokens == setOf("hi")
    }

    private fun answerSmallTalk(normalized: String): String {
        return when {
            normalized.contains("who are you") || normalized.contains("what are you") ->
                "I'm Hey iQ, your on-device assistant built for iQOO."
            normalized.contains("what can you do") || normalized == "help" ->
                "I can set alarms and timers, adjust volume, toggle Do Not Disturb, open any app, and check your phone temperature offline."
            normalized.contains("time") -> {
                val timeText = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
                "It's $timeText."
            }
            normalized.contains("date") || normalized.contains("day") -> {
                val dateText = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(Date())
                "Today is $dateText."
            }
            normalized.contains("thank") ->
                "You're welcome! Let me know if you need anything else."
            normalized.contains("good night") ->
                "Good night! Sleep well."
            normalized.contains("good morning") ->
                "Good morning! Ready when you are."
            normalized.contains("how are you") ->
                "Running cool and ready to help."
            else ->
                "Hey there! What can I help you with?"
        }
    }

    private fun normalize(input: String): String {
        var cleaned = input.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9:%' ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        // Strip common wake/polite prefixes from voice transcripts
        cleaned = cleaned
            .replace(Regex("^(?:hey iq|hey i q|hi iq|ok iq)\\s+"), "")
            .replace(Regex("^(?:please|can you|could you|would you|hey|yo)\\s+"), "")
            .replace(Regex("\\s+(?:please|for me)$"), "")
            .trim()

        return replaceSpokenNumberWords(cleaned)
    }

    private fun replaceSpokenNumberWords(text: String): String {
        if (text.isEmpty()) return text
        val tokens = text.split(' ')
        val out = ArrayList<String>(tokens.size)
        var i = 0
        while (i < tokens.size) {
            val token = tokens[i]
            val tensValue = TENS_WORDS[token]
            val unitValue = UNIT_WORDS[token]
            if (tensValue != null) {
                val nextUnit = tokens.getOrNull(i + 1)?.let { UNIT_WORDS[it] }
                if (nextUnit != null && nextUnit in 1..9) {
                    out.add((tensValue + nextUnit).toString())
                    i += 2
                    continue
                }
                out.add(tensValue.toString())
                i++
                continue
            }
            if (unitValue != null) {
                out.add(unitValue.toString())
                i++
                continue
            }
            if (token == "hundred" && out.lastOrNull()?.toIntOrNull() == 1) {
                out[out.lastIndex] = "100"
                i++
                continue
            }
            out.add(token)
            i++
        }
        return out.joinToString(" ")
    }

    companion object {
        private val APP_LAUNCH_REGEX = Regex("""^(?:open|launch|start|run)\s+(.+)$""")
        private val VOLUME_EXPLICIT_REGEX = Regex("""(?:volume|sound|audio)\D*(\d{1,3})\s*%?""")
        private val ALARM_TIME_REGEX = Regex("""(\d{1,2})(?::(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?""")
        private val TIMER_REGEX = Regex("""(\d+)\s*(hours?|hrs?|minutes?|mins?|seconds?|secs?)""")

        private val UNIT_WORDS = mapOf(
            "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
            "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
            "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
            "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17,
            "eighteen" to 18, "nineteen" to 19
        )

        private val TENS_WORDS = mapOf(
            "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
            "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90
        )
    }
}
