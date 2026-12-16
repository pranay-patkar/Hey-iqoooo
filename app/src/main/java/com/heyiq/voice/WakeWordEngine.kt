package com.heyiq.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

data class WakeDetectionEvent(
    val timestampMs: Long,
    val inlineCommand: String? = null
)

interface WakeWordEngine {
    val isActive: StateFlow<Boolean>
    val isModelReady: StateFlow<Boolean>
    val statusText: StateFlow<String>
    val wakeEvents: SharedFlow<WakeDetectionEvent>
    fun start()
    fun stop()
    suspend fun pauseForCommandCapture()
    fun cancelCommandCapture()
    fun resumeAfterCommandCapture()
    suspend fun listenForCommand(
        timeoutMs: Long = 7_000L,
        onPartial: (String) -> Unit = {}
    ): String?
    fun triggerSimulatedWake(inlineCommand: String? = null)
}

/**
 * Silent always-on offline "Hey iQ" wake-word & command engine powered by Vosk (16kHz PCM AudioRecord).
 * Auto-downloads vosk-model-small-en-in-0.4 (~36MB) once into filesDir/vosk-model, holds a
 * PARTIAL_WAKE_LOCK while active so listening stays alive when the screen turns off, and runs
 * with zero system chimes or mic popup dialogs.
 */
class VoskWakeWordEngine(
    context: Context
) : WakeWordEngine {

    private val appContext = context.applicationContext
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioMutex = Mutex()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private var voskModel: Model? = null
    private var wakeService: SpeechService? = null
    private var wakeRecognizer: Recognizer? = null
    private var partialWakeLock: PowerManager.WakeLock? = null
    private var startJob: Job? = null

    @Volatile
    private var activeCommandService: SpeechService? = null

    @Volatile
    private var activeCommandDeferred: CompletableDeferred<String?>? = null

    @Volatile
    private var commandCaptureCancelled = false

    @Volatile
    private var isPausedForCommand = false

    @Volatile
    private var lastWakeTimestampMs = 0L

    private val _isActive = MutableStateFlow(false)
    override val isActive: StateFlow<Boolean> = _isActive.asStateFlow()

    private val _isModelReady = MutableStateFlow(isModelInstalledOnDisk())
    override val isModelReady: StateFlow<Boolean> = _isModelReady.asStateFlow()

    private val _statusText = MutableStateFlow("Off — turn on once to listen silently")
    override val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _wakeEvents = MutableSharedFlow<WakeDetectionEvent>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val wakeEvents: SharedFlow<WakeDetectionEvent> = _wakeEvents.asSharedFlow()

    override fun start() {
        if (!hasMicPermission()) {
            _isActive.value = false
            _statusText.value = "Microphone permission required"
            return
        }
        if (_isActive.value && startJob?.isActive == true) return
        if (_isActive.value && wakeService != null) return

        _isActive.value = true
        isPausedForCommand = false
        acquirePartialWakeLock()

        startJob?.cancel()
        startJob = engineScope.launch {
            val model = ensureModelLoaded()
            if (model == null) {
                _isActive.value = false
                releasePartialWakeLock()
                return@launch
            }
            if (!_isActive.value || isPausedForCommand) return@launch
            startWakeListeningLocked()
        }
    }

    override fun stop() {
        _isActive.value = false
        isPausedForCommand = false
        startJob?.cancel()
        startJob = null
        _statusText.value = "Off — turn on once to listen silently"

        engineScope.launch {
            audioMutex.withLock {
                stopWakeServiceOnly()
                runCatching { voskModel?.close() }
                voskModel = null
            }
            releasePartialWakeLock()
        }
    }

    override suspend fun pauseForCommandCapture() {
        isPausedForCommand = true
        audioMutex.withLock {
            if (wakeService != null || wakeRecognizer != null) {
                stopWakeServiceOnly()
                Log.d(LOG_TAG, "Wake SpeechService stopped and shut down")
                delay(70L)
            }
        }
    }

    override fun cancelCommandCapture() {
        commandCaptureCancelled = true
        activeCommandDeferred?.complete(null)
        activeCommandDeferred = null
        runCatching { activeCommandService?.stop() }
    }

    override fun resumeAfterCommandCapture() {
        if (!_isActive.value) return
        isPausedForCommand = false
        engineScope.launch {
            delay(120L)
            if (_isActive.value && !isPausedForCommand) {
                startWakeListeningLocked()
            }
        }
    }

    override suspend fun listenForCommand(
        timeoutMs: Long,
        onPartial: (String) -> Unit
    ): String? {
        if (!hasMicPermission()) return null
        val model = ensureModelLoaded() ?: return null

        return audioMutex.withLock {
            if (wakeService != null || wakeRecognizer != null) {
                stopWakeServiceOnly()
                delay(80L)
            }

            commandCaptureCancelled = false
            val resultDeferred = CompletableDeferred<String?>()
            activeCommandDeferred = resultDeferred

            val finished = AtomicBoolean(false)
            var latestPartial = ""
            var silenceEndpointJob: Job? = null
            var commandRecognizer: Recognizer? = null
            var commandService: SpeechService? = null

            try {
                // Brand-new open-vocabulary Recognizer with NO grammar string
                commandRecognizer = Recognizer(model, SAMPLE_RATE_HZ)
                commandService = SpeechService(commandRecognizer, SAMPLE_RATE_HZ)
                activeCommandService = commandService

                val listener = object : RecognitionListener {
                    override fun onPartialResult(hypothesis: String?) {
                        if (finished.get() || commandCaptureCancelled) return
                        val partial = cleanTranscript(extractField(hypothesis, "partial"))
                        if (partial.isNotEmpty() && partial != latestPartial) {
                            latestPartial = partial
                            Log.d(LOG_TAG, "Partial text: '$partial'")
                            onPartial(partial)

                            silenceEndpointJob?.cancel()
                            silenceEndpointJob = engineScope.launch {
                                delay(PARTIAL_STABILITY_ENDPOINT_MS)
                                if (!commandCaptureCancelled && finished.compareAndSet(false, true)) {
                                    Log.d(LOG_TAG, "Final text (1000ms partial endpoint): '$partial'")
                                    runCatching { commandService.stop() }
                                    resultDeferred.complete(partial)
                                }
                            }
                        }
                    }

                    override fun onResult(hypothesis: String?) {
                        val text = cleanTranscript(extractField(hypothesis, "text"))
                        if (text.isNotEmpty() && finished.compareAndSet(false, true)) {
                            silenceEndpointJob?.cancel()
                            Log.d(LOG_TAG, "Final text (onResult): '$text'")
                            runCatching { commandService.stop() }
                            resultDeferred.complete(text)
                        }
                    }

                    override fun onFinalResult(hypothesis: String?) {
                        val text = cleanTranscript(extractField(hypothesis, "text"))
                        if (finished.compareAndSet(false, true)) {
                            silenceEndpointJob?.cancel()
                            val resolved = if (commandCaptureCancelled) {
                                null
                            } else {
                                text.ifEmpty { latestPartial.ifEmpty { null } }
                            }
                            Log.d(LOG_TAG, "Final text (onFinalResult): '$resolved'")
                            resultDeferred.complete(resolved)
                        }
                    }

                    override fun onError(exception: Exception?) {
                        Log.w(LOG_TAG, "Command SpeechService error: ${exception?.message}")
                        if (finished.compareAndSet(false, true)) {
                            silenceEndpointJob?.cancel()
                            val resolved = if (commandCaptureCancelled) null else latestPartial.ifEmpty { null }
                            resultDeferred.complete(resolved)
                        }
                    }

                    override fun onTimeout() {
                        if (finished.compareAndSet(false, true)) {
                            silenceEndpointJob?.cancel()
                            val resolved = if (commandCaptureCancelled) null else latestPartial.ifEmpty { null }
                            Log.d(LOG_TAG, "Command listening timeout: '$resolved'")
                            resultDeferred.complete(resolved)
                        }
                    }
                }

                commandService.startListening(listener)
                Log.d(LOG_TAG, "Command listening started (open-vocabulary Recognizer, timeout=${timeoutMs}ms)")

                val captured = withTimeoutOrNull(timeoutMs) {
                    resultDeferred.await()
                }
                if (commandCaptureCancelled) {
                    null
                } else if (captured == null && finished.compareAndSet(false, true)) {
                    silenceEndpointJob?.cancel()
                    runCatching { commandService.stop() }
                    latestPartial.ifEmpty { null }
                } else {
                    captured
                }
            } catch (err: Throwable) {
                Log.e(LOG_TAG, "Command capture failed", err)
                if (commandCaptureCancelled) null else latestPartial.ifEmpty { null }
            } finally {
                withContext(NonCancellable) {
                    silenceEndpointJob?.cancel()
                    if (activeCommandDeferred === resultDeferred) {
                        activeCommandDeferred = null
                    }
                    if (activeCommandService === commandService) {
                        activeCommandService = null
                    }
                    runCatching { commandService?.stop() }
                    runCatching { commandService?.shutdown() }
                    runCatching { commandRecognizer?.close() }
                    delay(70L)
                }
            }
        }
    }

    override fun triggerSimulatedWake(inlineCommand: String?) {
        _wakeEvents.tryEmit(
            WakeDetectionEvent(
                timestampMs = System.currentTimeMillis(),
                inlineCommand = inlineCommand?.trim()?.takeIf { it.isNotEmpty() }
            )
        )
    }

    private suspend fun startWakeListeningLocked() {
        audioMutex.withLock {
            if (!_isActive.value || isPausedForCommand) return
            val model = voskModel ?: return
            if (wakeService != null) return

            delay(80L)
            val firedThisCycle = AtomicBoolean(false)

            runCatching {
                val recognizer = Recognizer(model, SAMPLE_RATE_HZ, WAKE_GRAMMAR_JSON)
                val service = SpeechService(recognizer, SAMPLE_RATE_HZ)

                val wakeListener = object : RecognitionListener {
                    override fun onPartialResult(hypothesis: String?) {
                        val spoken = extractField(hypothesis, "partial")
                        handleWakeCandidate(spoken, firedThisCycle)
                    }

                    override fun onResult(hypothesis: String?) {
                        val spoken = extractField(hypothesis, "text")
                        handleWakeCandidate(spoken, firedThisCycle)
                    }

                    override fun onFinalResult(hypothesis: String?) {
                        val spoken = extractField(hypothesis, "text")
                        handleWakeCandidate(spoken, firedThisCycle)
                    }

                    override fun onError(exception: Exception?) {
                        if (_isActive.value && !isPausedForCommand) {
                            _statusText.value = "Restarting silent listener..."
                            engineScope.launch {
                                delay(800L)
                                audioMutex.withLock { stopWakeServiceOnly() }
                                if (_isActive.value && !isPausedForCommand) {
                                    startWakeListeningLocked()
                                }
                            }
                        }
                    }

                    override fun onTimeout() = Unit
                }

                wakeRecognizer = recognizer
                wakeService = service
                service.startListening(wakeListener)
                _statusText.value = "Listening silently for 'Hey iQ'..."
            }.onFailure {
                stopWakeServiceOnly()
                _statusText.value = "Voice listener error — retrying..."
            }
        }
    }

    private fun handleWakeCandidate(rawText: String, firedThisCycle: AtomicBoolean) {
        if (!_isActive.value || isPausedForCommand || rawText.isBlank()) return
        val normalized = rawText
            .lowercase(Locale.US)
            .replace("[unk]", " ")
            .replace(Regex("[^a-z ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (normalized.isEmpty()) return

        val matched = WAKE_PHRASES.any { phrase -> normalized.contains(phrase) }
        if (!matched) return

        val now = System.currentTimeMillis()
        if (now - lastWakeTimestampMs < WAKE_DEBOUNCE_MS) return
        if (!firedThisCycle.compareAndSet(false, true)) return

        lastWakeTimestampMs = now
        isPausedForCommand = true
        Log.d(LOG_TAG, "Wake detected: '$normalized'")
        _wakeEvents.tryEmit(WakeDetectionEvent(timestampMs = now, inlineCommand = null))
    }

    private fun stopWakeServiceOnly() {
        runCatching { wakeService?.stop() }
        runCatching { wakeService?.shutdown() }
        runCatching { wakeRecognizer?.close() }
        wakeService = null
        wakeRecognizer = null
    }

    private suspend fun ensureModelLoaded(): Model? {
        voskModel?.let { return it }

        val modelDir = File(appContext.filesDir, MODEL_DIR_NAME)
        if (!isModelInstalledOnDisk()) {
            val downloaded = downloadAndUnzipModel(modelDir)
            if (!downloaded) return null
        }

        _statusText.value = "Loading offline voice model..."
        return withContext(Dispatchers.IO) {
            runCatching {
                LibVosk.setLogLevel(LogLevel.WARNINGS)
                Model(modelDir.absolutePath).also { loaded ->
                    voskModel = loaded
                    _isModelReady.value = true
                }
            }.getOrElse {
                _isModelReady.value = false
                _statusText.value = "Offline model failed to load — tap to retry"
                null
            }
        }
    }

    private suspend fun downloadAndUnzipModel(modelDir: File): Boolean {
        return withContext(Dispatchers.IO) {
            val tempZip = File(appContext.filesDir, "vosk-model.zip.part")
            try {
                _statusText.value = "Downloading offline voice model (0%)..."
                val request = Request.Builder().url(VOSK_MODEL_URL).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        _statusText.value = "Offline model download failed — tap to retry"
                        return@withContext false
                    }
                    val body = response.body ?: run {
                        _statusText.value = "Offline model download failed — tap to retry"
                        return@withContext false
                    }

                    val totalBytes = body.contentLength()
                    var downloadedBytes = 0L
                    var lastPercent = -1

                    body.byteStream().use { input ->
                        FileOutputStream(tempZip).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloadedBytes += read
                                if (totalBytes > 0) {
                                    val percent = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        _statusText.value = "Downloading offline voice model ($percent%)..."
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                }

                _statusText.value = "Preparing offline voice model..."
                if (modelDir.exists()) {
                    modelDir.deleteRecursively()
                }
                modelDir.mkdirs()

                val canonicalRoot = modelDir.canonicalPath
                ZipInputStream(BufferedInputStream(FileInputStream(tempZip))).use { zip ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        // Strip top-level archive folder (e.g. vosk-model-small-en-in-0.4/)
                        val strippedName = entry.name.substringAfter('/', missingDelimiterValue = entry.name)
                        if (strippedName.isEmpty()) {
                            zip.closeEntry()
                            continue
                        }

                        val outFile = File(modelDir, strippedName)
                        val canonicalOut = outFile.canonicalPath
                        if (!canonicalOut.startsWith(canonicalRoot + File.separator) && canonicalOut != canonicalRoot) {
                            throw SecurityException("Blocked unsafe zip entry: ${entry.name}")
                        }

                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                while (true) {
                                    val count = zip.read(buffer)
                                    if (count == -1) break
                                    fos.write(buffer, 0, count)
                                }
                            }
                        }
                        zip.closeEntry()
                    }
                }

                tempZip.delete()
                if (!File(modelDir, "am/final.mdl").exists()) {
                    _statusText.value = "Offline model incomplete — tap to retry"
                    return@withContext false
                }

                File(modelDir, READY_MARKER).writeText("ready")
                _isModelReady.value = true
                true
            } catch (_: Throwable) {
                runCatching { tempZip.delete() }
                _statusText.value = "Offline model download failed — tap to retry"
                false
            }
        }
    }

    private fun isModelInstalledOnDisk(): Boolean {
        val modelDir = File(appContext.filesDir, MODEL_DIR_NAME)
        return File(modelDir, READY_MARKER).exists() && File(modelDir, "am/final.mdl").exists()
    }

    private fun extractField(hypothesisJson: String?, field: String): String {
        if (hypothesisJson.isNullOrBlank()) return ""
        return runCatching {
            JSONObject(hypothesisJson).optString(field, "").trim()
        }.getOrDefault("")
    }

    private fun cleanTranscript(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace("[unk]", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun acquirePartialWakeLock() {
        runCatching {
            if (partialWakeLock == null) {
                partialWakeLock = powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "HeyIQ::WakeWordPartialLock"
                ).apply {
                    setReferenceCounted(false)
                }
            }
            if (partialWakeLock?.isHeld == false) {
                partialWakeLock?.acquire()
            }
        }
    }

    private fun releasePartialWakeLock() {
        runCatching {
            partialWakeLock?.let { lock ->
                if (lock.isHeld) lock.release()
            }
        }
        partialWakeLock = null
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val LOG_TAG = "HeyIQ_Voice"
        private const val SAMPLE_RATE_HZ = 16_000.0f
        private const val PARTIAL_STABILITY_ENDPOINT_MS = 1_000L
        private const val MODEL_DIR_NAME = "vosk-model"
        private const val READY_MARKER = ".ready"
        private const val WAKE_DEBOUNCE_MS = 1_500L
        private const val VOSK_MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip"

        private const val WAKE_GRAMMAR_JSON =
            """["hey iq", "hey i q", "hey iqoo", "hey eye q", "hey ik", "hi iq", "ok iq", "hey a q", "[unk]"]"""

        private val WAKE_PHRASES = listOf(
            "hey iq",
            "hey i q",
            "hey iqoo",
            "hey eye q",
            "hey ik",
            "hi iq",
            "ok iq",
            "hey a q"
        )
    }
}
