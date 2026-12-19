package com.heyiq.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.random.Random

/**
 * Offline English Text-to-Speech speaker preferring local non-network voices,
 * with non-repeating wake greetings and UtteranceProgressListener synchronization.
 */
class OfflineVoiceSpeaker(context: Context) {

    private val appContext = context.applicationContext
    private val speakMutex = Mutex()
    private val readyDeferred = CompletableDeferred<Boolean>()
    private val pendingUtterances = ConcurrentHashMap<String, () -> Unit>()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private var lastGreetingIndex = -1
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(appContext) { status ->
            val engine = tts
            if (status == TextToSpeech.SUCCESS && engine != null) {
                configureOfflineEnglish(engine)
                attachProgressListener(engine)
                readyDeferred.complete(true)
            } else {
                readyDeferred.complete(false)
            }
        }
    }

    fun nextWakeGreeting(): String {
        val candidates = WAKE_GREETINGS.indices.filter { it != lastGreetingIndex }
        val chosenIndex = candidates[Random.nextInt(candidates.size)]
        lastGreetingIndex = chosenIndex
        return WAKE_GREETINGS[chosenIndex]
    }

    suspend fun speakAndAwait(text: String, timeoutMs: Long = DEFAULT_REPLY_WAIT_MS) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        val initialized = withTimeoutOrNull(1_500L) { readyDeferred.await() } ?: false
        val engine = tts
        if (!initialized || engine == null) return

        speakMutex.withLock {
            val utteranceId = UUID.randomUUID().toString()
            _isSpeaking.value = true
            val startedAt = System.currentTimeMillis()
            try {
                val completed = withTimeoutOrNull(timeoutMs) {
                    suspendCancellableCoroutine<Unit> { continuation ->
                        val finish: () -> Unit = {
                            if (continuation.isActive) {
                                continuation.resume(Unit)
                            }
                        }
                        pendingUtterances[utteranceId] = finish

                        continuation.invokeOnCancellation {
                            pendingUtterances.remove(utteranceId)
                            runCatching { engine.stop() }
                            _isSpeaking.value = false
                        }

                        val params = Bundle().apply {
                            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
                        }
                        val result = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                        if (result == TextToSpeech.ERROR) {
                            Log.w(LOG_TAG, "TTS speak() returned ERROR for '$clean'")
                            pendingUtterances.remove(utteranceId)?.invoke()
                        }
                    }
                    true
                }
                if (completed == null) {
                    Log.w(LOG_TAG, "TTS safety fallback timer (${timeoutMs}ms) fired — proceeding")
                    if (timeoutMs <= GREETING_WAIT_MS) {
                        runCatching { engine.stop() }
                    }
                } else {
                    Log.d(LOG_TAG, "TTS done in ${System.currentTimeMillis() - startedAt}ms: '$clean'")
                }
            } finally {
                pendingUtterances.remove(utteranceId)
                _isSpeaking.value = false
            }
        }
    }

    fun stop() {
        runCatching { tts?.stop() }
        val callbacks = pendingUtterances.values.toList()
        pendingUtterances.clear()
        callbacks.forEach { it.invoke() }
        _isSpeaking.value = false
    }

    fun release() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun configureOfflineEnglish(engine: TextToSpeech) {
        val defaultLocale = Locale.getDefault()
        val preferredLocale = if (defaultLocale.language.equals("en", ignoreCase = true)) {
            defaultLocale
        } else {
            Locale.US
        }

        val langStatus = engine.setLanguage(preferredLocale)
        if (langStatus == TextToSpeech.LANG_MISSING_DATA ||
            langStatus == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            engine.setLanguage(Locale.US)
        }

        engine.setPitch(1.0f)
        engine.setSpeechRate(1.05f)

        runCatching {
            val voices = engine.voices.orEmpty()
            val offlineEnglish = voices
                .asSequence()
                .filter { voice ->
                    voice.locale.language.equals("en", ignoreCase = true) &&
                        !voice.isNetworkConnectionRequired &&
                        !voice.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                }
                .sortedWith(
                    compareByDescending<Voice> { it.locale == preferredLocale }
                        .thenByDescending { it.locale == Locale.US }
                        .thenByDescending { it.quality }
                )
                .firstOrNull()

            if (offlineEnglish != null) {
                engine.voice = offlineEnglish
            }
        }
    }

    private fun attachProgressListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _isSpeaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId != null) {
                    pendingUtterances.remove(utteranceId)?.invoke()
                }
                if (pendingUtterances.isEmpty()) {
                    _isSpeaking.value = false
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                onDone(utteranceId)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                onDone(utteranceId)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                onDone(utteranceId)
            }
        })
    }

    companion object {
        private const val LOG_TAG = "HeyIQ_Voice"
        const val GREETING_WAIT_MS = 2_500L
        private const val DEFAULT_REPLY_WAIT_MS = 10_000L

        private val WAKE_GREETINGS = listOf(
            "Yes, need any help?",
            "I'm listening, go ahead.",
            "Hey! What can I do for you?",
            "Right here. What do you need?",
            "Ready when you are."
        )
    }
}
