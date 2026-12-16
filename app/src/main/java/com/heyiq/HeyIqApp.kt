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
import com.heyiq.agent.CloudPlannerClient
import com.heyiq.camera.VisionTextExtractor
import com.heyiq.hardware.ShizukuBridge
import com.heyiq.hardware.SystemControlExecutor
import com.heyiq.hardware.ThermalBatteryMonitor
import com.heyiq.overlay.WakeScreenActivity
import com.heyiq.router.IntentRouter
import com.heyiq.router.LocalAiEngine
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AppContainer(private val appContext: Context) {
    val database: HeyIqDatabase = HeyIqDatabase.create(appContext)
    val shizukuBridge: ShizukuBridge = ShizukuBridge()
    val systemControlExecutor: SystemControlExecutor = SystemControlExecutor(appContext, shizukuBridge)
    val thermalBatteryMonitor: ThermalBatteryMonitor = ThermalBatteryMonitor(appContext)
    val cloudPlannerClient: CloudPlannerClient = CloudPlannerClient()
    val localAiEngine: LocalAiEngine = LocalAiEngine(
        context = appContext,
        systemControlExecutor = systemControlExecutor,
        thermalBatteryMonitor = thermalBatteryMonitor
    )
    val intentRouter: IntentRouter = IntentRouter(
        localAiEngine = localAiEngine,
        cloudPlannerClient = cloudPlannerClient
    )
    val voiceWakePreferences: VoiceWakePreferences = VoiceWakePreferences(appContext)
    val offlineVoiceSpeaker: OfflineVoiceSpeaker = OfflineVoiceSpeaker(appContext)
    val voiceCommandManager: VoiceCommandManager = VoiceCommandManager(appContext)
    val wakeWordEngine: WakeWordEngine = VoskWakeWordEngine(appContext)
    val agentOrchestrator: AgentOrchestrator = AgentOrchestrator(
        intentRouter = intentRouter,
        systemControlExecutor = systemControlExecutor,
        thermalBatteryMonitor = thermalBatteryMonitor,
        actionLogDao = database.actionLogDao(),
        voiceSpeaker = offlineVoiceSpeaker,
        wakeWordEngine = wakeWordEngine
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
                        wakeWordEngine.resumeAfterCommandCapture()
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
    }

    fun startManualVoiceCapture() {
        activeWakeSessionJob?.cancel()
        activeWakeSessionJob = coordinatorScope.launch {
            offlineVoiceSpeaker.stop()
            wakeWordEngine.pauseForCommandCapture()
            agentOrchestrator.setListening(true)

            if (wakeWordEngine.isModelReady.value && hasMicPermission()) {
                val captured = wakeWordEngine.listenForCommand(
                    timeoutMs = COMMAND_WINDOW_MS,
                    onPartial = { partial -> agentOrchestrator.setListening(true, partial) }
                )
                if (!isActive) return@launch
                if (!captured.isNullOrBlank()) {
                    agentOrchestrator.handleCommand(captured)
                } else {
                    agentOrchestrator.showTransientNoticeAndCollapse(
                        headline = "Hey iQ",
                        detail = "Didn't catch anything. Say \"Hey iQ\" anytime."
                    )
                    wakeWordEngine.resumeAfterCommandCapture()
                }
            } else {
                voiceCommandManager.startListening()
            }
        }
    }

    fun stopManualVoiceCapture() {
        activeWakeSessionJob?.cancel()
        wakeWordEngine.cancelCommandCapture()
        voiceCommandManager.stopListening()
        agentOrchestrator.setListening(false)
        wakeWordEngine.resumeAfterCommandCapture()
    }

    fun dismissWakeSession() {
        Log.d("HeyIQ_Voice", "Dismiss wake session requested — stopping TTS & listening")
        activeWakeSessionJob?.cancel()
        offlineVoiceSpeaker.stop()
        voiceCommandManager.stopListening()
        wakeWordEngine.cancelCommandCapture()
        agentOrchestrator.dismissActiveBar()
        releaseScreenWakeLock()
        wakeWordEngine.resumeAfterCommandCapture()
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
    }

    private suspend fun handleWakeWordTriggered(wakeEvent: WakeDetectionEvent) {
        triggerLightHaptic()
        wakeDisplayAndShowLockscreenIfNeeded()
        offlineVoiceSpeaker.stop()

        val inlineCmd = wakeEvent.inlineCommand
        if (!inlineCmd.isNullOrBlank()) {
            agentOrchestrator.handleCommand(inlineCmd)
            return
        }

        // 1. Stop Vosk wake-word SpeechService cleanly BEFORE speaking greeting
        wakeWordEngine.pauseForCommandCapture()
        if (!kotlin.coroutines.coroutineContext.isActive) return

        // 2. Display & speak varied random offline greeting (with 2.5s safety timer)
        val greeting = offlineVoiceSpeaker.nextWakeGreeting()
        agentOrchestrator.setGreeting(greeting)
        offlineVoiceSpeaker.speakAndAwait(greeting)
        if (!kotlin.coroutines.coroutineContext.isActive) return

        // 3. Immediately switch to open-vocabulary offline command listening
        agentOrchestrator.setListening(true)
        if (wakeWordEngine.isModelReady.value && hasMicPermission()) {
            val command = wakeWordEngine.listenForCommand(
                timeoutMs = COMMAND_WINDOW_MS,
                onPartial = { partial -> agentOrchestrator.setListening(true, partial) }
            )
            if (!kotlin.coroutines.coroutineContext.isActive) return
            if (!command.isNullOrBlank()) {
                agentOrchestrator.handleCommand(command)
            } else {
                agentOrchestrator.showTransientNoticeAndCollapse(
                    headline = "Hey iQ",
                    detail = "Ready whenever you need me."
                )
                wakeWordEngine.resumeAfterCommandCapture()
            }
        } else if (hasMicPermission()) {
            voiceCommandManager.startListening()
        } else {
            agentOrchestrator.showTransientNoticeAndCollapse(
                headline = "Hey iQ",
                detail = "Allow microphone access to listen."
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
        private const val SCREEN_WAKE_TIMEOUT_MS = 12_000L
        private const val COMMAND_WINDOW_MS = 7_000L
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
