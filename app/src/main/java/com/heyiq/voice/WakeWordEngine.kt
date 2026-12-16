package com.heyiq.voice

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
 * Always-on offline-preferred "Hey iQ" wake-word listener using Android SpeechRecognizer
 * on the Main looper, holding a lightweight PARTIAL_WAKE_LOCK while active and backing off
 * safely on transient recognition errors.
 */
class OfflineWakeWordEngine(
    context: Context
) : WakeWordEngine {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager

    private var recognizer: SpeechRecognizer? = null
    private var partialWakeLock: PowerManager.WakeLock? = null
    private var isPausedForCommand = false
    private var consecutiveErrors = 0
    private var beepMutedByUs = false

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
            if (!hasMicPermission() || !SpeechRecognizer.isRecognitionAvailable(appContext)) {
                _isActive.value = false
                releasePartialWakeLock()
                return@post
            }
            if (_isActive.value) return@post

            isPausedForCommand = false
            consecutiveErrors = 0
            _isActive.value = true
            acquirePartialWakeLock()
            beginListeningCycle()
        }
    }

    override fun stop() {
        mainHandler.post {
            _isActive.value = false
            isPausedForCommand = false
            consecutiveErrors = 0
            mainHandler.removeCallbacks(restartRunnable)
            restoreNotificationBeep()
            destroyRecognizer()
            releasePartialWakeLock()
        }
    }

    override fun pauseForCommandCapture() {
        mainHandler.post {
            if (!_isActive.value) return@post
            isPausedForCommand = true
            mainHandler.removeCallbacks(restartRunnable)
            restoreNotificationBeep()
            destroyRecognizer()
        }
    }

    override fun resumeAfterCommandCapture() {
        mainHandler.post {
            if (!_isActive.value) return@post
            if (!isPausedForCommand) return@post
            isPausedForCommand = false
            consecutiveErrors = 0
            scheduleRestart(delayMs = 450L)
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
            recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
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

        suppressNotificationBeepIfPermitted()
        runCatching {
            recognizer?.startListening(intent)
        }.onFailure {
            restoreNotificationBeep()
            destroyRecognizer()
            scheduleRestart(delayMs = nextExponentialBackoffMs())
        }
    }

    private fun nextExponentialBackoffMs(): Long {
        consecutiveErrors = (consecutiveErrors + 1).coerceAtMost(4)
        val shift = (consecutiveErrors - 1).coerceIn(0, 3)
        return (400L * (1 shl shift)).coerceIn(400L, 1_500L)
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

    private fun suppressNotificationBeepIfPermitted() {
        if (beepMutedByUs) return
        if (!notificationManager.isNotificationPolicyAccessGranted) return
        runCatching {
            audioManager.adjustStreamVolume(
                AudioManager.STREAM_NOTIFICATION,
                AudioManager.ADJUST_MUTE,
                0
            )
            beepMutedByUs = true
        }
    }

    private fun restoreNotificationBeep() {
        if (!beepMutedByUs) return
        runCatching {
            audioManager.adjustStreamVolume(
                AudioManager.STREAM_NOTIFICATION,
                AudioManager.ADJUST_UNMUTE,
                0
            )
        }
        beepMutedByUs = false
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private val wakeListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            consecutiveErrors = 0
            restoreNotificationBeep()
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            restoreNotificationBeep()
            if (!_isActive.value || isPausedForCommand) return

            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                stop()
                return
            }

            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT
            ) {
                destroyRecognizer()
            }

            scheduleRestart(nextExponentialBackoffMs())
        }

        override fun onResults(results: Bundle?) {
            restoreNotificationBeep()
            if (!_isActive.value || isPausedForCommand) return

            val candidates = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()

            val detected = candidates.firstNotNullOfOrNull { extractWakePhrase(it) }
            if (detected != null) {
                consecutiveErrors = 0
                // Pause immediately before emitting so TTS greeting / command capture never hears wake mic
                isPausedForCommand = true
                destroyRecognizer()
                _wakeEvents.tryEmit(
                    WakeDetectionEvent(
                        timestampMs = System.currentTimeMillis(),
                        inlineCommand = detected.inlineCommand
                    )
                )
            } else {
                consecutiveErrors = 0
                scheduleRestart(delayMs = 400L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    companion object {
        private val WAKE_PHRASE_REGEX = Regex(
            """\b(?:hey\s+eye\s+q|hey\s+i\s+q|hey\s+iqoo|hey\s+iq|hey\s+ik|hi\s+iq|ok\s+iq)\b[\s,.:;!?-]*""",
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
