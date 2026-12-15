package com.heyiq

import android.app.Application
import android.content.Context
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
import com.heyiq.voice.WakeWordEngine

class AppContainer(context: Context) {
    val database: HeyIqDatabase = HeyIqDatabase.create(context)
    val shizukuBridge: ShizukuBridge = ShizukuBridge()
    val systemControlExecutor: SystemControlExecutor = SystemControlExecutor(context, shizukuBridge)
    val thermalBatteryMonitor: ThermalBatteryMonitor = ThermalBatteryMonitor(context)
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
    val voiceCommandManager: VoiceCommandManager = VoiceCommandManager(context)
    val wakeWordEngine: WakeWordEngine = OfflineWakeWordEngine()
    val visionTextExtractor: VisionTextExtractor = VisionTextExtractor(agentOrchestrator)
}

class HeyIqApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
        container.thermalBatteryMonitor.startMonitoring()
    }

    override fun onTerminate() {
        container.thermalBatteryMonitor.stopMonitoring()
        container.voiceCommandManager.release()
        super.onTerminate()
    }
}
