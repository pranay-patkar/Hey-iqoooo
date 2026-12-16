package com.heyiq.ui.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.heyiq.AppContainer
import com.heyiq.agent.PillUiState
import com.heyiq.ai.ModelState
import com.heyiq.hardware.ThermalSnapshot
import com.heyiq.storage.ActionLogEntity
import com.heyiq.ui.permissions.PermissionHelper
import com.heyiq.ui.permissions.PermissionStatusSnapshot
import com.heyiq.voice.VoiceTranscriptEvent
import com.heyiq.voice.WakeForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DashboardViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _permissions = MutableStateFlow(PermissionStatusSnapshot())
    val permissions: StateFlow<PermissionStatusSnapshot> = _permissions.asStateFlow()

    val thermalState: StateFlow<ThermalSnapshot> = container.thermalBatteryMonitor.thermalState
    val pillState: StateFlow<PillUiState> = container.agentOrchestrator.pillState
    val isListening: StateFlow<Boolean> = container.voiceCommandManager.isListening
    val isVoiceWakePreferred: StateFlow<Boolean> = container.voiceWakePreferences.isVoiceWakeEnabled
    val isVoiceWakeActive: StateFlow<Boolean> = container.wakeWordEngine.isActive
    val wakeStatusText: StateFlow<String> = container.wakeWordEngine.statusText
    val modelState: StateFlow<ModelState> = container.onDeviceLlmEngine.modelState

    val actionLogs: StateFlow<List<ActionLogEntity>> =
        container.database.actionLogDao()
            .observeRecent(limit = 25)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    private val _consoleInput = MutableStateFlow("")
    val consoleInput: StateFlow<String> = _consoleInput.asStateFlow()

    init {
        viewModelScope.launch {
            container.voiceCommandManager.events.collect { event ->
                when (event) {
                    is VoiceTranscriptEvent.Partial -> {
                        _consoleInput.value = event.text
                    }
                    is VoiceTranscriptEvent.Final,
                    is VoiceTranscriptEvent.Error -> {
                        _consoleInput.value = ""
                    }
                }
            }
        }
    }

    fun refreshPermissions(context: Context) {
        _permissions.value = PermissionHelper.checkAll(context)
    }

    /**
     * Auto-restores WakeForegroundService on launch/resume whenever the user previously
     * turned on the one-time "Hey iQ" Voice Wake toggle.
     */
    fun ensureAlwaysOnActive(context: Context) {
        val status = PermissionHelper.checkAll(context)
        _permissions.value = status
        container.onDeviceLlmEngine.refreshStatusAndWarmUpIfPresent()

        if (!container.voiceWakePreferences.isEnabled()) return

        if (status.microphoneGranted &&
            (!WakeForegroundService.isRunning.value || !container.wakeWordEngine.isActive.value)
        ) {
            WakeForegroundService.start(context)
        }
    }

    fun onConsoleInputChanged(value: String) {
        _consoleInput.value = value
    }

    fun submitCommand(commandText: String = _consoleInput.value) {
        val trimmed = commandText.trim()
        if (trimmed.isEmpty()) return
        if (commandText == _consoleInput.value) {
            _consoleInput.value = ""
        }
        viewModelScope.launch {
            container.agentOrchestrator.handleCommand(trimmed)
        }
    }

    fun toggleVoiceInput() {
        if (container.voiceCommandManager.isListening.value) {
            container.stopManualVoiceCapture()
        } else {
            container.startManualVoiceCapture()
        }
    }

    fun toggleVoiceWake(context: Context) {
        val currentlyPreferred = container.voiceWakePreferences.isEnabled()
        if (currentlyPreferred) {
            container.voiceWakePreferences.setEnabled(false)
            WakeForegroundService.stop(context)
            container.wakeWordEngine.stop()
            return
        }

        container.voiceWakePreferences.setEnabled(true)
        val status = PermissionHelper.checkAll(context)
        _permissions.value = status

        if (!status.batteryOptimizationIgnored &&
            !container.voiceWakePreferences.hasPromptedBatteryOptimization()
        ) {
            container.voiceWakePreferences.markBatteryOptimizationPrompted()
            PermissionHelper.launchIgnoreBatteryOptimizations(context)
        }

        if (status.microphoneGranted) {
            WakeForegroundService.start(context)
        }
    }

    fun triggerTestWake() {
        container.wakeWordEngine.triggerSimulatedWake()
    }

    fun simulateThermalAlert43C() {
        container.thermalBatteryMonitor.simulateThermalAlert(43.0f)
    }

    fun clearThermalSimulation() {
        container.thermalBatteryMonitor.clearSimulation()
    }

    fun clearLogs() {
        viewModelScope.launch {
            container.database.actionLogDao().clearAll()
        }
    }

    fun downloadLocalModel() {
        container.onDeviceLlmEngine.startDownload()
    }

    fun cancelLocalModelDownload() {
        container.onDeviceLlmEngine.cancelDownload()
    }

    fun reloadLocalModel() {
        container.onDeviceLlmEngine.reloadFromDiskAsync()
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DashboardViewModel(container) as T
        }
    }
}
