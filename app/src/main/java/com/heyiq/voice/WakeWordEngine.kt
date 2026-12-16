package com.heyiq.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class WakeDetectionEvent(
    val timestampMs: Long,
    val inlineCommand: String? = null
)

interface WakeWordEngine {
    val isActive: StateFlow<Boolean>
    val wakeEvents: SharedFlow<WakeDetectionEvent>
    fun start()
    fun stop()
    fun pauseForCommandCapture()
    fun resumeAfterCommandCapture()
    fun triggerSimulatedWake(inlineCommand: String? = null)
}

/**
 * Hands-free "Hey iQ" wake-word listener using Android SpeechRecognizer
 * (preferring offline recognition) with safe restart backoff and phonetic matching.
 */
class OfflineWakeWordEngine(
    private val context: Context
) : WakeWordEngine {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isPausedForCommand = false
    private var consecutiveErrors = 0

    private val _isActive = MutableStateFlow(false)
    override val isActive: StateFlow<Boolean> = _isActive.asStateFlow()

    private val _wakeEvents = MutableSharedFlow<WakeDetectionEvent>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    override val wakeEvents: SharedFlow<WakeDetectionEvent> = _wakeEvents.asSharedFlow()

    private val restartRunnable = Runnable {
        if (_isActive.value && !isPausedForCommand) {
            beginListeningCycle()
        }
    }

    override fun start() {
        mainHandler.post {
            if (!hasMicPermission() || !SpeechRecognizer.isRecognitionAvailable(context)) {
                _isActive.value = false
                return@post
            }
            if (_isActive.value) return@post

            isPausedForCommand = false
            consecutiveErrors = 0
            _isActive.value = true
            beginListeningCycle()
        }
    }

    override fun stop() {
        mainHandler.post {
            _isActive.value = false
            isPausedForCommand = false
            consecutiveErrors = 0
            mainHandler.removeCallbacks(restartRunnable)
            destroyRecognizer()
        }
    }

    override fun pauseForCommandCapture() {
        mainHandler.post {
            if (!_isActive.value) return@post
            isPausedForCommand = true
            mainHandler.removeCallbacks(restartRunnable)
            destroyRecognizer()
        }
    }

    override fun resumeAfterCommandCapture() {
        mainHandler.post {
            if (!_isActive.value) return@post
            if (!isPausedForCommand) return@post
            isPausedForCommand = false
            scheduleRestart(delayMs = 500L)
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

    private fun beginListeningCycle() {
        if (!_isActive.value || isPausedForCommand || !hasMicPermission()) return

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(wakeListener)
            }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }

        runCatching {
            recognizer?.startListening(intent)
        }.onFailure {
            destroyRecognizer()
            scheduleRestart(delayMs = 1_500L)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (_isActive.value && !isPausedForCommand) {
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    private fun destroyRecognizer() {
        runCatching {
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private val wakeListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            consecutiveErrors = 0
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            if (!_isActive.value || isPausedForCommand) return

            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                stop()
                return
            }

            consecutiveErrors++
            val backoffMs = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 550L
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT -> {
                    destroyRecognizer()
                    (1_000L * consecutiveErrors.coerceAtMost(4))
                }
                else -> (1_500L * consecutiveErrors.coerceAtMost(5))
            }
            scheduleRestart(backoffMs)
        }

        override fun onResults(results: Bundle?) {
            if (!_isActive.value || isPausedForCommand) return

            val candidates = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()

            val detected = candidates.firstNotNullOfOrNull { extractWakePhrase(it) }
            if (detected != null) {
                consecutiveErrors = 0
                _wakeEvents.tryEmit(
                    WakeDetectionEvent(
                        timestampMs = System.currentTimeMillis(),
                        inlineCommand = detected.inlineCommand
                    )
                )
                // If an inline command was included, continue wake listening after a brief pause;
                // if wake-only, FloatingPillService will pause wake engine while capturing command.
                if (detected.inlineCommand != null) {
                    scheduleRestart(delayMs = 900L)
                }
            } else {
                scheduleRestart(delayMs = 450L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    companion object {
        private val WAKE_PHRASE_REGEX = Regex(
            """\b(?:hey\s+eye\s+q|hey\s+i\s+q|hey\s+iqoo|hey\s+iq|hey\s+ik|hi\s+iq)\b[\s,.:;!?-]*""",
            RegexOption.IGNORE_CASE
        )

        data class WakeParseResult(
            val inlineCommand: String?
        )

        fun extractWakePhrase(transcript: String): WakeParseResult? {
            val match = WAKE_PHRASE_REGEX.find(transcript) ?: return null
            val remainder = transcript.substring(match.range.last + 1).trim()
            return WakeParseResult(
                inlineCommand = remainder.takeIf { it.isNotEmpty() }
            )
        }
    }
}
