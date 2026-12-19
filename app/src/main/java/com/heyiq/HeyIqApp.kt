package com.heyiq

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.heyiq.agent.AgentOrchestrator
import com.heyiq.ai.HybridAiBrain
import com.heyiq.ai.LocalToolAgent
import com.heyiq.ai.OnDeviceLlmEngine
import com.heyiq.camera.VisionTextExtractor
import com.heyiq.hardware.ShizukuBridge
import com.heyiq.hardware.SystemControlExecutor
import com.heyiq.hardware.ThermalBatteryMonitor
import com.heyiq.overlay.WakeScreenActivity
import com.heyiq.router.IntentRouter
import com.heyiq.storage.HeyIqDatabase
import com.heyiq.voice.OfflineVoiceSpeaker
import com.heyiq.voice.VoiceCommandManager
import com.heyiq.voice.VoiceTranscriptEvent
import com.heyiq.voice.VoiceWakePreferences
import com.heyiq.voice.VoskWakeWordEngine
import com.heyiq.voice.WakeDetectionEvent
import com.heyiq.voice.WakeWordEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AppContainer(private val appContext: Context) {
    val database: HeyIqDatabase = HeyIqDatabase.create(appContext)
    val shizukuBridge: ShizukuBridge = ShizukuBridge()
    val systemControlExecutor: SystemControlExecutor = SystemControlExecutor(appContext, shizukuBridge)
    val thermalBatteryMonitor: ThermalBatteryMonitor = ThermalBatteryMonitor(appContext)
    val onDeviceLlmEngine: OnDeviceLlmEngine = OnDeviceLlmEngine(appContext)
    val voiceWakePreferences: VoiceWakePreferences = VoiceWakePreferences(appContext)
    val localToolAgent: LocalToolAgent = LocalToolAgent(
        llmEngine = onDeviceLlmEngine,
        systemControlExecutor = systemControlExecutor,
        thermalBatteryMonitor = thermalBatteryMonitor
    )
    val hybridAiBrain: HybridAiBrain = HybridAiBrain(
        appContext = appContext,
        localToolAgent = localToolAgent,
        systemControlExecutor = systemControlExecutor,
        thermalBatteryMonitor = thermalBatteryMonitor
    )
    val intentRouter: IntentRouter = IntentRouter(
        hybridAiBrain = hybridAiBrain
    )
    val offlineVoiceSpeaker: OfflineVoiceSpeaker = OfflineVoiceSpeaker(appContext)
    val voiceCommandManager: VoiceCommandManager = VoiceCommandManager(appContext)
    val wakeWordEngine: WakeWordEngine = VoskWakeWordEngine(appContext)
    val agentOrchestrator: AgentOrchestrator = AgentOrchestrator(
        intentRouter = intentRouter,
        systemControlExecutor = systemControlExecutor,
        thermalBatteryMonitor = thermalBatteryMonitor,
        actionLogDao = database.actionLogDao(),
        voiceSpeaker = offlineVoiceSpeaker
    )
    val visionTextExtractor: VisionTextExtractor = VisionTextExtractor(agentOrchestrator)

    private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeScreenWakeLock: PowerManager.WakeLock? = null
    private val releaseWakeLockRunnable = Runnable { releaseScreenWakeLock() }

    private var activeWakeSessionJob: Job? = null
    private var collectorsStarted = false

    fun startVoiceCoordinators() {
        if (collectorsStarted) return
        collectorsStarted = true

        coordinatorScope.launch {
            voiceCommandManager.events.collect { event ->
                when (event) {
                    is VoiceTranscriptEvent.Partial ->
                        agentOrchestrator.setListening(true, event.text)
                    is VoiceTranscriptEvent.Final -> {
                        agentOrchestrator.setListening(false)
                        agentOrchestrator.handleCommand(event.text)
                    }
                    is VoiceTranscriptEvent.Error -> {
                        agentOrchestrator.setListening(false)
                    }
                }
            }
        }

        coordinatorScope.launch {
            wakeWordEngine.wakeEvents.collect { wakeEvent ->
                activeWakeSessionJob?.cancel()
                activeWakeSessionJob = coordinatorScope.launch {
                    handleWakeWordTriggered(wakeEvent)
                }
            }
        }

        // Silently restart Vosk wake-word standby ONLY once the wake overlay is closed AND reply TTS has finished.
        coordinatorScope.launch {
            combine(
                agentOrchestrator.pillState.map { it.isAwakeBarVisible },
                offlineVoiceSpeaker.isSpeaking
            ) { overlayVisible, speaking ->
                !overlayVisible && !speaking
            }
                .distinctUntilChanged()
                .drop(1)
                .collect { readyForWakeStandby ->
                    if (readyForWakeStandby) {
                        delay(200L)
                        val stillClosedAndQuiet =
                            !agentOrchestrator.pillState.value.isAwakeBarVisible &&
                                !offlineVoiceSpeaker.isSpeaking.value
                        if (stillClosedAndQuiet && voiceWakePreferences.isEnabled()) {
                            wakeWordEngine.resumeAfterCommandCapture()
                        }
                    }
                }
        }
    }

    fun startManualVoiceCapture() {
        activeWakeSessionJob?.cancel()
        agentOrchestrator.cancelAutoCollapse()
        activeWakeSessionJob = coordinatorScope.launch {
            offlineVoiceSpeaker.stop()
            voiceCommandManager.stopListening()
            wakeWordEngine.cancelCommandCapture()
            wakeWordEngine.pauseForCommandCapture()
            delay(80L)
            if (!isActive) return@launch

            if (!hasMicPermission()) {
                agentOrchestrator.showTransientNoticeAndCollapse(
                    headline = "Hey iQ",
                    detail = "Allow microphone access to listen.",
                    collapseDelayMs = NO_SPEECH_NOTICE_MS
                )
                return@launch
            }

            captureCommandHybrid()
        }
    }

    fun enterTypingMode() {
        activeWakeSessionJob?.cancel()
        offlineVoiceSpeaker.stop()
        voiceCommandManager.stopListening()
        wakeWordEngine.cancelCommandCapture()
        agentOrchestrator.setTypingMode(true)
        coordinatorScope.launch {
            wakeWordEngine.pauseForCommandCapture()
        }
    }

    fun submitTypedOverlayCommand(rawText: String) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return
        activeWakeSessionJob?.cancel()
        activeWakeSessionJob = coordinatorScope.launch {
            offlineVoiceSpeaker.stop()
            voiceCommandManager.stopListening()
            wakeWordEngine.cancelCommandCapture()
            wakeWordEngine.pauseForCommandCapture()
            agentOrchestrator.handleCommand(trimmed)
        }
    }

    fun stopManualVoiceCapture() {
        activeWakeSessionJob?.cancel()
        wakeWordEngine.cancelCommandCapture()
        voiceCommandManager.stopListening()
        agentOrchestrator.setListening(false)
        if (!agentOrchestrator.pillState.value.isAwakeBarVisible &&
            !offlineVoiceSpeaker.isSpeaking.value &&
            voiceWakePreferences.isEnabled()
        ) {
            wakeWordEngine.resumeAfterCommandCapture()
        }
    }

    fun dismissWakeSession() {
        Log.d("HeyIQ_Voice", "Dismiss wake session requested — stopping TTS & listening")
        activeWakeSessionJob?.cancel()
        offlineVoiceSpeaker.stop()
        voiceCommandManager.stopListening()
        wakeWordEngine.cancelCommandCapture()
        agentOrchestrator.dismissActiveBar()
        releaseScreenWakeLock()
        if (voiceWakePreferences.isEnabled()) {
            wakeWordEngine.resumeAfterCommandCapture()
        }
    }

    fun triggerLightHaptic() {
        runCatching {
            val effect = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                manager.defaultVibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val vibrator = appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                vibrator.vibrate(effect)
            }
        }
    }

    fun releaseResources() {
        activeWakeSessionJob?.cancel()
        mainHandler.removeCallbacks(releaseWakeLockRunnable)
        releaseScreenWakeLock()
        thermalBatteryMonitor.stopMonitoring()
        wakeWordEngine.stop()
        voiceCommandManager.release()
        offlineVoiceSpeaker.release()
        onDeviceLlmEngine.close()
    }

    private suspend fun handleWakeWordTriggered(wakeEvent: WakeDetectionEvent) {
        triggerLightHaptic()
        wakeDisplayAndShowLockscreenIfNeeded()
        offlineVoiceSpeaker.stop()
        voiceCommandManager.stopListening()
        wakeWordEngine.cancelCommandCapture()

        // 1. Stop Vosk wake-word SpeechService cleanly BEFORE speaking greeting
        wakeWordEngine.pauseForCommandCapture()
        if (!kotlin.coroutines.coroutineContext.isActive) return

        val inlineCmd = wakeEvent.inlineCommand
        if (!inlineCmd.isNullOrBlank()) {
            agentOrchestrator.handleCommand(inlineCmd)
            return
        }

        // 2. Display & speak varied random offline greeting (with 2.5s safety timer)
        val greeting = offlineVoiceSpeaker.nextWakeGreeting()
        agentOrchestrator.setGreeting(greeting)
        offlineVoiceSpeaker.speakAndAwait(greeting, OfflineVoiceSpeaker.GREETING_WAIT_MS)
        if (!kotlin.coroutines.coroutineContext.isActive) return

        // 3. Anti-echo pause so the mic never captures speaker tail ("for you")
        delay(POST_GREETING_ECHO_DELAY_MS)
        if (!kotlin.coroutines.coroutineContext.isActive) return

        if (!hasMicPermission()) {
            agentOrchestrator.showTransientNoticeAndCollapse(
                headline = "Hey iQ",
                detail = "Allow microphone access to listen.",
                collapseDelayMs = NO_SPEECH_NOTICE_MS
            )
            return
        }

        // 4. Launch single-shot Android SpeechRecognizer (Vosk fallback only if engine unavailable)
        captureCommandHybrid()
    }

    private suspend fun captureCommandHybrid() {
        agentOrchestrator.setListening(true)

        if (voiceCommandManager.isAvailable()) {
            when (
                val capture = voiceCommandManager.captureSingleUtterance(
                    timeoutMs = COMMAND_WINDOW_MS,
                    languageTag = "en-IN",
                    onPartial = { partial -> agentOrchestrator.setListening(true, partial) }
                )
            ) {
                is com.heyiq.voice.SingleCaptureResult.Success -> {
                    if (!kotlin.coroutines.coroutineContext.isActive) return
                    agentOrchestrator.handleCommand(capture.transcript)
                }

                com.heyiq.voice.SingleCaptureResult.NoSpeech -> {
                    if (!kotlin.coroutines.coroutineContext.isActive) return
                    agentOrchestrator.showTransientNoticeAndCollapse(
                        headline = "Hey iQ",
                        detail = "Didn't catch that. Tap Mic or Keyboard.",
                        collapseDelayMs = NO_SPEECH_NOTICE_MS
                    )
                }

                is com.heyiq.voice.SingleCaptureResult.UnavailableOrError -> {
                    if (!kotlin.coroutines.coroutineContext.isActive) return
                    Log.w("HeyIQ_Voice", "SpeechRecognizer unavailable (${capture.code}: ${capture.message}); checking Vosk fallback")
                    fallbackToVoskCommandOrPrompt()
                }
            }
        } else {
            fallbackToVoskCommandOrPrompt()
        }
    }

    private suspend fun fallbackToVoskCommandOrPrompt() {
        if (wakeWordEngine.isModelReady.value) {
            val captured = wakeWordEngine.listenForCommand(
                timeoutMs = COMMAND_WINDOW_MS,
                onPartial = { partial -> agentOrchestrator.setListening(true, partial) }
            )
            if (!kotlin.coroutines.coroutineContext.isActive) return
            if (!captured.isNullOrBlank()) {
                agentOrchestrator.handleCommand(captured)
            } else {
                agentOrchestrator.showTransientNoticeAndCollapse(
                    headline = "Hey iQ",
                    detail = "Didn't catch that. Tap Mic or Keyboard.",
                    collapseDelayMs = NO_SPEECH_NOTICE_MS
                )
            }
        } else {
            agentOrchestrator.showTransientNoticeAndCollapse(
                headline = "Hey iQ",
                detail = "Speech unavailable. Tap Keyboard to type.",
                collapseDelayMs = NO_SPEECH_NOTICE_MS
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeDisplayAndShowLockscreenIfNeeded() {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        val keyguardManager = appContext.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

        if (!powerManager.isInteractive || keyguardManager.isKeyguardLocked) {
            releaseScreenWakeLock()
            val wakeLock = powerManager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "HeyIQ::VoiceWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(SCREEN_WAKE_TIMEOUT_MS)
            }
            activeScreenWakeLock = wakeLock
            mainHandler.removeCallbacks(releaseWakeLockRunnable)
            mainHandler.postDelayed(releaseWakeLockRunnable, SCREEN_WAKE_TIMEOUT_MS)

            WakeScreenActivity.launch(appContext)
            if (!powerManager.isInteractive) {
                WakeScreenActivity.postFullScreenWakeNotification(appContext)
            }
        }
    }

    private fun releaseScreenWakeLock() {
        runCatching {
            activeScreenWakeLock?.let { lock ->
                if (lock.isHeld) lock.release()
            }
        }
        activeScreenWakeLock = null
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        private const val SCREEN_WAKE_TIMEOUT_MS = 10_000L
        private const val COMMAND_WINDOW_MS = 8_500L
        private const val POST_GREETING_ECHO_DELAY_MS = 350L
        private const val NO_SPEECH_NOTICE_MS = 4_000L
    }
}

class HeyIqApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
        container.thermalBatteryMonitor.startMonitoring()
        container.startVoiceCoordinators()
    }

    override fun onTerminate() {
        container.releaseResources()
        super.onTerminate()
    }
}
