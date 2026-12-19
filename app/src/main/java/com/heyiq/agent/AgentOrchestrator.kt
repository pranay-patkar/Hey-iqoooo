package com.heyiq.agent

import android.util.Log
import com.heyiq.accessibility.HeyIqAccessibilityService
import com.heyiq.hardware.SystemControlExecutor
import com.heyiq.hardware.ThermalBatteryMonitor
import com.heyiq.router.CommandResult
import com.heyiq.router.IntentRouter
import com.heyiq.storage.ActionLogDao
import com.heyiq.storage.ActionLogEntity
import com.heyiq.voice.OfflineVoiceSpeaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class PillVisualMode {
    IDLE,
    GREETING,
    LISTENING,
    EXECUTING,
    SPEAKING,
    THERMAL_ALERT
}

data class PillUiState(
    val mode: PillVisualMode = PillVisualMode.IDLE,
    val headline: String = "Hey iQ",
    val detail: String = "Ready",
    val lastLatencyMs: Long? = null,
    val isAwakeBarVisible: Boolean = false,
    val isTypingMode: Boolean = false
)

class AgentOrchestrator(
    private val intentRouter: IntentRouter,
    private val systemControlExecutor: SystemControlExecutor,
    private val thermalBatteryMonitor: ThermalBatteryMonitor,
    private val actionLogDao: ActionLogDao,
    private val voiceSpeaker: OfflineVoiceSpeaker
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var autoCollapseJob: Job? = null

    private val _pillState = MutableStateFlow(PillUiState())
    val pillState: StateFlow<PillUiState> = _pillState.asStateFlow()

    init {
        scope.launch {
            thermalBatteryMonitor.thermalState.collect { thermal ->
                if (thermal.isAlertTriggered) {
                    autoCollapseJob?.cancel()
                    _pillState.value = PillUiState(
                        mode = PillVisualMode.THERMAL_ALERT,
                        headline = "${thermal.temperatureCelsius.toInt()}°C · Getting warm",
                        detail = thermal.recommendedAction,
                        isAwakeBarVisible = true,
                        isTypingMode = false
                    )
                } else if (_pillState.value.mode == PillVisualMode.THERMAL_ALERT) {
                    _pillState.value = PillUiState(
                        mode = PillVisualMode.IDLE,
                        headline = "Hey iQ",
                        detail = "Running cool (${thermal.temperatureCelsius.toInt()}°C)",
                        isAwakeBarVisible = true,
                        isTypingMode = false
                    )
                    scheduleAutoCollapse()
                }
            }
        }
    }

    fun setGreeting(greetingText: String) {
        autoCollapseJob?.cancel()
        _pillState.value = PillUiState(
            mode = PillVisualMode.GREETING,
            headline = "Hey iQ",
            detail = greetingText,
            isAwakeBarVisible = true,
            isTypingMode = false
        )
    }

    fun setListening(listening: Boolean, partialText: String = "") {
        if (listening) {
            autoCollapseJob?.cancel()
            _pillState.value = PillUiState(
                mode = PillVisualMode.LISTENING,
                headline = "Hey iQ",
                detail = partialText.ifBlank { "Listening..." },
                isAwakeBarVisible = true,
                isTypingMode = false
            )
        } else if (_pillState.value.mode == PillVisualMode.LISTENING) {
            _pillState.value = PillUiState(
                mode = PillVisualMode.IDLE,
                headline = "Hey iQ",
                detail = "Ready",
                isAwakeBarVisible = false,
                isTypingMode = false
            )
        }
    }

    fun setTypingMode(enabled: Boolean) {
        autoCollapseJob?.cancel()
        _pillState.value = PillUiState(
            mode = PillVisualMode.IDLE,
            headline = "Hey iQ",
            detail = if (enabled) "Ask Hey iQ..." else _pillState.value.detail,
            lastLatencyMs = _pillState.value.lastLatencyMs,
            isAwakeBarVisible = true,
            isTypingMode = enabled
        )
    }

    fun cancelAutoCollapse() {
        autoCollapseJob?.cancel()
        autoCollapseJob = null
    }

    fun showTransientNoticeAndCollapse(
        headline: String,
        detail: String,
        collapseDelayMs: Long = AUTO_COLLAPSE_DELAY_MS
    ) {
        autoCollapseJob?.cancel()
        _pillState.value = PillUiState(
            mode = PillVisualMode.IDLE,
            headline = headline,
            detail = detail,
            isAwakeBarVisible = true,
            isTypingMode = false
        )
        scheduleAutoCollapse(collapseDelayMs)
    }

    fun dismissActiveBar() {
        autoCollapseJob?.cancel()
        voiceSpeaker.stop()
        _pillState.value = PillUiState(
            mode = PillVisualMode.IDLE,
            headline = "Hey iQ",
            detail = "Ready",
            isAwakeBarVisible = false,
            isTypingMode = false
        )
    }

    suspend fun handleCommand(rawCommand: String): CommandResult {
        autoCollapseJob?.cancel()
        val command = rawCommand.trim()

        _pillState.value = PillUiState(
            mode = PillVisualMode.EXECUTING,
            headline = "Hey iQ",
            detail = command.take(56).ifBlank { "Working on it..." },
            isAwakeBarVisible = true,
            isTypingMode = false
        )

        val routed = intentRouter.routeWithMeta(command)
        val result = routed.commandResult
        Log.d("HeyIQ_Voice", "Executed command '$command' -> $result (autoClose=${routed.shouldAutoCloseOverlay})")

        val spokenReply: String
        val pillHeadline: String
        val latencyMs: Long?

        when (result) {
            is CommandResult.LocalExecuted -> {
                logAction(command, "LOCAL_LLM_${result.tier.name}", result.summary, result.latencyMs, true)
                spokenReply = result.summary
                pillHeadline = "Hey iQ"
                latencyMs = result.latencyMs
            }

            is CommandResult.CloudPlanned -> {
                executePlannedActions(result.actions)
                logAction(command, "PLANNED", result.summary, result.latencyMs, true)
                spokenReply = result.summary
                pillHeadline = "Hey iQ"
                latencyMs = result.latencyMs
            }

            is CommandResult.NeedsPermission -> {
                logAction(command, "NEEDS_PERMISSION", result.reason, 0L, false)
                spokenReply = result.reason
                pillHeadline = "Setup needed"
                latencyMs = null
            }

            is CommandResult.Error -> {
                logAction(command, "ERROR", result.message, 0L, false)
                spokenReply = result.message
                pillHeadline = "Hey iQ"
                latencyMs = null
            }
        }

        _pillState.value = PillUiState(
            mode = PillVisualMode.SPEAKING,
            headline = pillHeadline,
            detail = spokenReply,
            lastLatencyMs = latencyMs,
            isAwakeBarVisible = true,
            isTypingMode = false
        )

        if (routed.shouldAutoCloseOverlay) {
            // Speak asynchronously without ever calling voiceSpeaker.stop() when the overlay closes,
            // so short confirmations ("Opening YouTube.") finish naturally without clipping.
            scope.launch {
                voiceSpeaker.speakAndAwait(spokenReply)
            }
            delay(AUTO_CLOSE_VISUAL_BEAT_MS)
            _pillState.value = PillUiState(
                mode = PillVisualMode.IDLE,
                headline = pillHeadline,
                detail = spokenReply,
                lastLatencyMs = latencyMs,
                isAwakeBarVisible = false,
                isTypingMode = false
            )
        } else {
            try {
                voiceSpeaker.speakAndAwait(spokenReply)
            } finally {
                val current = _pillState.value
                if (current.mode == PillVisualMode.SPEAKING && !current.isTypingMode) {
                    _pillState.value = PillUiState(
                        mode = PillVisualMode.IDLE,
                        headline = pillHeadline,
                        detail = spokenReply,
                        lastLatencyMs = latencyMs,
                        isAwakeBarVisible = true,
                        isTypingMode = false
                    )
                    scheduleAutoCollapse(AUTO_COLLAPSE_DELAY_MS)
                }
            }
        }

        return result
    }

    private fun scheduleAutoCollapse(delayMs: Long = AUTO_COLLAPSE_DELAY_MS) {
        autoCollapseJob?.cancel()
        autoCollapseJob = scope.launch {
            delay(delayMs)
            val current = _pillState.value
            if (current.mode == PillVisualMode.IDLE && !current.isTypingMode) {
                _pillState.value = PillUiState(
                    mode = PillVisualMode.IDLE,
                    headline = "Hey iQ",
                    detail = "Ready",
                    lastLatencyMs = current.lastLatencyMs,
                    isAwakeBarVisible = false,
                    isTypingMode = false
                )
            }
        }
    }

    private fun executePlannedActions(actions: List<AgentAction>): Int {
        var dispatched = 0
        val accService = HeyIqAccessibilityService.instance

        for (action in actions) {
            when (action) {
                is AgentAction.TapNode -> {
                    accService?.tapNodeBySelector(action.resourceId, action.text)
                    dispatched++
                }
                is AgentAction.TypeText -> {
                    accService?.typeTextIntoNode(action.resourceId, action.hintOrText, action.value)
                    dispatched++
                }
                is AgentAction.Scroll -> {
                    accService?.scrollActiveScreen(action.forward)
                    dispatched++
                }
                is AgentAction.OpenApp -> {
                    systemControlExecutor.launchAppByPackage(action.packageName)
                    dispatched++
                }
                is AgentAction.SystemToggle -> {
                    if (action.target.equals("dnd", ignoreCase = true)) {
                        systemControlExecutor.setDoNotDisturb(action.enabled)
                    } else if (action.target.equals("wifi", ignoreCase = true)) {
                        systemControlExecutor.openWifiSettingsOrToggle(action.enabled)
                    }
                    dispatched++
                }
                is AgentAction.Reply, is AgentAction.Done -> {
                    dispatched++
                }
            }
        }
        return dispatched
    }

    private suspend fun logAction(
        command: String,
        route: String,
        summary: String,
        latencyMs: Long,
        success: Boolean
    ) {
        actionLogDao.insert(
            ActionLogEntity(
                command = command,
                route = route,
                summary = summary,
                latencyMs = latencyMs,
                success = success
            )
        )
    }

    companion object {
        private const val AUTO_COLLAPSE_DELAY_MS = 4_500L
        private const val AUTO_CLOSE_VISUAL_BEAT_MS = 1_200L
    }
}
