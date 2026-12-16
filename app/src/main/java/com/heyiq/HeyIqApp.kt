package com.heyiq

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.heyiq.agent.AgentOrchestrator
import com.heyiq.agent.CloudPlannerClient
import com.heyiq.camera.VisionTextExtractor
import com.heyiq.hardware.ShizukuBridge
import com.heyiq.hardware.SystemControlExecutor
import com.heyiq.hardware.ThermalBatteryMonitor
import com.heyiq.router.IntentRouter
import com.heyiq.storage.HeyIqDatabase
import com.heyiq.voice.OfflineWakeWordEngine
import com.heyiq.voice.VoiceCommandManager
import com.heyiq.voice.VoiceTranscriptEvent
import com.heyiq.voice.WakeDetectionEvent
import com.heyiq.voice.WakeWordEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AppContainer(private val appContext: Context) {
    val database: HeyIqDatabase = HeyIqDatabase.create(appContext)
    val shizukuBridge: ShizukuBridge = ShizukuBridge()
    val systemControlExecutor: SystemControlExecutor = SystemControlExecutor(appContext, shizukuBridge)
    val thermalBatteryMonitor: ThermalBatteryMonitor = ThermalBatteryMonitor(appContext)
    val cloudPlannerClient: CloudPlannerClient = CloudPlannerClient()
    val intentRouter: IntentRouter = IntentRouter(
        systemControlExecutor = systemControlExecutor,
        thermalBatteryMonitor = thermalBatteryMonitor,
        cloudPlannerClient = cloudPlannerClient
    )
    val agentOrchestrator: AgentOrchestrator = AgentOrchestrator(
        intentRouter = intentRouter,
        systemControlExecutor = systemControlExecutor,
        thermalBatteryMonitor = thermalBatteryMonitor,
        actionLogDao = database.actionLogDao()
    )
    val voiceCommandManager: VoiceCommandManager = VoiceCommandManager(appContext)
    val wakeWordEngine: WakeWordEngine = OfflineWakeWordEngine(appContext)
    val visionTextExtractor: VisionTextExtractor = VisionTextExtractor(agentOrchestrator)

    private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeScreenWakeLock: PowerManager.WakeLock? = null
    private val releaseWakeLockRunnable = Runnable { releaseScreenWakeLock() }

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
                        wakeWordEngine.resumeAfterCommandCapture()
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
                handleWakeWordTriggered(wakeEvent)
            }
        }
    }

    fun startManualVoiceCapture() {
        coordinatorScope.launch {
            val wasWakeActive = wakeWordEngine.isActive.value
            if (wasWakeActive) {
                wakeWordEngine.pauseForCommandCapture()
                delay(180L)
            }
            agentOrchestrator.setListening(true)
            voiceCommandManager.startListening()
        }
    }

    fun stopManualVoiceCapture() {
        voiceCommandManager.stopListening()
        agentOrchestrator.setListening(false)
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
        mainHandler.removeCallbacks(releaseWakeLockRunnable)
        releaseScreenWakeLock()
        thermalBatteryMonitor.stopMonitoring()
        wakeWordEngine.stop()
        voiceCommandManager.release()
    }

    private suspend fun handleWakeWordTriggered(wakeEvent: WakeDetectionEvent) {
        wakeDeviceScreen()
        triggerLightHaptic()

        val inlineCmd = wakeEvent.inlineCommand
        if (!inlineCmd.isNullOrBlank()) {
            agentOrchestrator.setListening(true, inlineCmd)
            agentOrchestrator.handleCommand(inlineCmd)
        } else {
            wakeWordEngine.pauseForCommandCapture()
            agentOrchestrator.setListening(true, "Listening...")
            delay(180L)
            voiceCommandManager.startListening()
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeDeviceScreen() {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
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
    }

    private fun releaseScreenWakeLock() {
        runCatching {
            activeScreenWakeLock?.let { lock ->
                if (lock.isHeld) lock.release()
            }
        }
        activeScreenWakeLock = null
    }

    companion object {
        private const val SCREEN_WAKE_TIMEOUT_MS = 6_000L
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
