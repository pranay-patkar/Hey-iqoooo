package com.heyiq.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

sealed class VoiceTranscriptEvent {
    data class Partial(val text: String) : VoiceTranscriptEvent()
    data class Final(val text: String) : VoiceTranscriptEvent()
    data class Error(val code: Int, val message: String) : VoiceTranscriptEvent()
}

sealed class SingleCaptureResult {
    data class Success(val transcript: String) : SingleCaptureResult()
    data object NoSpeech : SingleCaptureResult()
    data class UnavailableOrError(val code: Int, val message: String) : SingleCaptureResult()
}

/**
 * Single-shot on-device Android SpeechRecognizer wrapper for high-accuracy command capture.
 * Used ONLY once per wake / manual Mic tap (never in a restart loop, zero repetitive beeps).
 */
class VoiceCommandManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _events = MutableSharedFlow<VoiceTranscriptEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<VoiceTranscriptEvent> = _events.asSharedFlow()

    @Volatile
    private var activeSingleDeferred: CompletableDeferred<SingleCaptureResult>? = null

    @Volatile
    private var activePartialCallback: ((String) -> Unit)? = null

    @Volatile
    private var latestSinglePartial: String = ""

    private val singleFinished = AtomicBoolean(true)

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    /**
     * Runs a single-shot Android SpeechRecognizer session (en-IN, free-form, offline-preferred)
     * streaming live partials to [onPartial] and returning the final transcript immediately.
     */
    suspend fun captureSingleUtterance(
        timeoutMs: Long = 8_500L,
        languageTag: String = DEFAULT_LANGUAGE_TAG,
        onPartial: (String) -> Unit = {}
    ): SingleCaptureResult {
        if (!isAvailable()) {
            Log.w(LOG_TAG, "Android SpeechRecognizer unavailable on this device")
            return SingleCaptureResult.UnavailableOrError(-1, "Speech recognition unavailable")
        }

        val deferred = CompletableDeferred<SingleCaptureResult>()
        activeSingleDeferred = deferred
        activePartialCallback = onPartial
        latestSinglePartial = ""
        singleFinished.set(false)

        mainHandler.post {
            runCatching {
                recognizer?.destroy()
                recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
                    setRecognitionListener(listener)
                }

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                }

                _isListening.value = true
                recognizer?.startListening(intent)
                Log.d(LOG_TAG, "Single-shot SpeechRecognizer started (lang=$languageTag)")
            }.onFailure { err ->
                Log.e(LOG_TAG, "Failed to start SpeechRecognizer", err)
                _isListening.value = false
                if (singleFinished.compareAndSet(false, true)) {
                    deferred.complete(
                        SingleCaptureResult.UnavailableOrError(-1, err.localizedMessage ?: "Mic error")
                    )
                }
            }
        }

        return try {
            val result = withTimeoutOrNull(timeoutMs) {
                deferred.await()
            }
            result ?: run {
                if (singleFinished.compareAndSet(false, true)) {
                    val fallback = latestSinglePartial.trim()
                    if (fallback.isNotEmpty()) {
                        Log.d(LOG_TAG, "SpeechRecognizer timeout — using partial: '$fallback'")
                        SingleCaptureResult.Success(fallback)
                    } else {
                        Log.d(LOG_TAG, "SpeechRecognizer timed out with no speech")
                        SingleCaptureResult.NoSpeech
                    }
                } else {
                    SingleCaptureResult.NoSpeech
                }
            }
        } finally {
            withContext(NonCancellable) {
                activeSingleDeferred = null
                activePartialCallback = null
                singleFinished.set(true)
                mainHandler.post {
                    _isListening.value = false
                    runCatching { recognizer?.stopListening() }
                    runCatching { recognizer?.destroy() }
                    recognizer = null
                }
            }
        }
    }

    fun startListening(languageTag: String = DEFAULT_LANGUAGE_TAG) {
        mainHandler.post {
            if (!isAvailable()) {
                _events.tryEmit(
                    VoiceTranscriptEvent.Error(
                        code = -1,
                        message = "Speech recognition service is unavailable on this device."
                    )
                )
                return@post
            }

            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
                    setRecognitionListener(listener)
                }
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }

            _isListening.value = true
            recognizer?.startListening(intent)
        }
    }

    fun stopListening() {
        val pending = activeSingleDeferred
        if (pending != null && singleFinished.compareAndSet(false, true)) {
            pending.complete(SingleCaptureResult.NoSpeech)
        }
        activeSingleDeferred = null
        activePartialCallback = null
        mainHandler.post {
            _isListening.value = false
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }

    fun release() {
        stopListening()
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _isListening.value = true
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            _isListening.value = false
        }

        override fun onError(error: Int) {
            _isListening.value = false
            val msg = mapErrorCode(error)
            Log.w(LOG_TAG, "SpeechRecognizer onError($error): $msg")

            val pending = activeSingleDeferred
            if (pending != null) {
                if (singleFinished.compareAndSet(false, true)) {
                    val partial = latestSinglePartial.trim()
                    if (partial.isNotEmpty() &&
                        (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == SpeechRecognizer.ERROR_NO_MATCH)
                    ) {
                        pending.complete(SingleCaptureResult.Success(partial))
                    } else if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ) {
                        pending.complete(SingleCaptureResult.NoSpeech)
                    } else {
                        pending.complete(SingleCaptureResult.UnavailableOrError(error, msg))
                    }
                }
                return
            }

            _events.tryEmit(VoiceTranscriptEvent.Error(code = error, message = msg))
        }

        override fun onResults(results: Bundle?) {
            _isListening.value = false
            val best = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()

            Log.d(LOG_TAG, "SpeechRecognizer onResults: '$best'")

            val pending = activeSingleDeferred
            if (pending != null) {
                if (singleFinished.compareAndSet(false, true)) {
                    val resolved = best.ifEmpty { latestSinglePartial.trim() }
                    if (resolved.isNotEmpty()) {
                        pending.complete(SingleCaptureResult.Success(resolved))
                    } else {
                        pending.complete(SingleCaptureResult.NoSpeech)
                    }
                }
                return
            }

            if (best.isNotEmpty()) {
                _events.tryEmit(VoiceTranscriptEvent.Final(best))
            } else {
                _events.tryEmit(
                    VoiceTranscriptEvent.Error(
                        code = SpeechRecognizer.ERROR_NO_MATCH,
                        message = "No speech recognized"
                    )
                )
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()

            if (partial.isEmpty()) return
            Log.d(LOG_TAG, "SpeechRecognizer partial: '$partial'")

            if (activeSingleDeferred != null) {
                latestSinglePartial = partial
                activePartialCallback?.invoke(partial)
            } else {
                _events.tryEmit(VoiceTranscriptEvent.Partial(partial))
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun mapErrorCode(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
        SpeechRecognizer.ERROR_CLIENT -> "Speech client error"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
        SpeechRecognizer.ERROR_NETWORK -> "Network unavailable for speech recognition"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout for speech recognition"
        SpeechRecognizer.ERROR_NO_MATCH -> "No speech recognized"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy"
        SpeechRecognizer.ERROR_SERVER -> "Speech service error"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out"
        else -> "Speech recognizer error ($code)"
    }

    companion object {
        private const val LOG_TAG = "HeyIQ_Voice"
        private const val DEFAULT_LANGUAGE_TAG = "en-IN"
    }
}
