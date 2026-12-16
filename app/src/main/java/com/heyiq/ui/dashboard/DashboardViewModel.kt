package com.heyiq.ui.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.heyiq.AppContainer
import com.heyiq.agent.PillUiState
import com.heyiq.hardware.ThermalSnapshot
import com.heyiq.overlay.FloatingPillService
import com.heyiq.storage.ActionLogEntity
import com.heyiq.ui.permissions.PermissionHelper
import com.heyiq.ui.permissions.PermissionStatusSnapshot
import com.heyiq.voice.VoiceTranscriptEvent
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
    val isPillRunning: StateFlow<Boolean> = FloatingPillService.isRunning
    val isListening: StateFlow<Boolean> = container.voiceCommandManager.isListening
    val isVoiceWakePreferred: StateFlow<Boolean> = container.voiceWakePreferences.isVoiceWakeEnabled
    val isVoiceWakeActive: StateFlow<Boolean> = container.wakeWordEngine.isActive
    val aiStatusLabel: String = container.localAiEngine.slmAdapter.statusLabel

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
     * Automatically starts FloatingPillService + hands-free "Hey iQ" wake detection
     * as soon as RECORD_AUDIO and SYSTEM_ALERT_WINDOW are granted when voice_wake_enabled is true.
     */
    fun ensureAlwaysOnActive(context: Context) {
        val status = PermissionHelper.checkAll(context)
        _permissions.value = status

        if (!container.voiceWakePreferences.isEnabled()) return

        if (status.overlayGranted && status.microphoneGranted) {
            if (!FloatingPillService.isRunning.value || !container.wakeWordEngine.isActive.value) {
                FloatingPillService.start(context)
            }
        } else if (status.microphoneGranted && !container.wakeWordEngine.isActive.value) {
            container.wakeWordEngine.start()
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
            container.wakeWordEngine.stop()
            return
        }

        container.voiceWakePreferences.setEnabled(true)
        val status = PermissionHelper.checkAll(context)
        if (!status.microphoneGranted) return

        if (status.overlayGranted) {
            FloatingPillService.start(context)
        } else {
            container.wakeWordEngine.start()
        }
    }

    fun toggleFloatingPill(context: Context) {
        if (FloatingPillService.isRunning.value) {
            FloatingPillService.stop(context)
        } else if (PermissionHelper.checkAll(context).overlayGranted) {
            FloatingPillService.start(context)
        } else {
            PermissionHelper.launchOverlaySettings(context)
        }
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

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DashboardViewModel(container) as T
        }
    }
}
