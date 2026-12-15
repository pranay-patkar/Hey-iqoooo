package com.heyiq.agent

import com.heyiq.accessibility.HeyIqAccessibilityService
import com.heyiq.hardware.SystemControlExecutor
import com.heyiq.hardware.ThermalBatteryMonitor
import com.heyiq.router.CommandResult
import com.heyiq.router.IntentRouter
import com.heyiq.storage.ActionLogDao
import com.heyiq.storage.ActionLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class PillVisualMode {
    IDLE,
    LISTENING,
    EXECUTING,
    THERMAL_ALERT
}

data class PillUiState(
    val mode: PillVisualMode = PillVisualMode.IDLE,
    val headline: String = "Hey iQ",
    val detail: String = "Ready · Tap for quick controls",
    val lastLatencyMs: Long? = null
)

class AgentOrchestrator(
    private val intentRouter: IntentRouter,
    private val systemControlExecutor: SystemControlExecutor,
    private val thermalBatteryMonitor: ThermalBatteryMonitor,
    private val actionLogDao: ActionLogDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _pillState = MutableStateFlow(PillUiState())
    val pillState: StateFlow<PillUiState> = _pillState.asStateFlow()

    init {
        scope.launch {
            thermalBatteryMonitor.thermalState.collect { thermal ->
                if (thermal.isAlertTriggered) {
                    _pillState.value = PillUiState(
                        mode = PillVisualMode.THERMAL_ALERT,
                        headline = "Thermal ${thermal.temperatureCelsius}°C",
                        detail = thermal.recommendedAction
                    )
                } else if (_pillState.value.mode == PillVisualMode.THERMAL_ALERT) {
                    _pillState.value = PillUiState(
                        mode = PillVisualMode.IDLE,
                        headline = "Hey iQ",
                        detail = "Thermals normal (${thermal.temperatureCelsius}°C)"
                    )
                }
            }
        }
    }

    fun setListening(listening: Boolean, partialText: String = "") {
        if (listening) {
            _pillState.value = PillUiState(
                mode = PillVisualMode.LISTENING,
                headline = "Listening...",
                detail = partialText.ifBlank { "Speak a command or toggle" }
            )
        } else if (_pillState.value.mode == PillVisualMode.LISTENING) {
            _pillState.value = PillUiState(mode = PillVisualMode.IDLE)
        }
    }

    suspend fun handleCommand(rawCommand: String): CommandResult {
        val command = rawCommand.trim()
        _pillState.value = PillUiState(
            mode = PillVisualMode.EXECUTING,
            headline = "Routing...",
            detail = command.take(48)
        )

        val uiTreeJson = HeyIqAccessibilityService.instance?.dumpActiveWindowTreeJson() ?: "[]"
        val result = intentRouter.route(command, uiTreeJson)

        when (result) {
            is CommandResult.LocalExecuted -> {
                logAction(command, "LOCAL_${result.tier.name}", result.summary, result.latencyMs, true)
                _pillState.value = PillUiState(
                    mode = PillVisualMode.IDLE,
                    headline = "Done · ${result.latencyMs}ms",
                    detail = result.summary,
                    lastLatencyMs = result.latencyMs
                )
            }

            is CommandResult.CloudPlanned -> {
                val executedCount = executePlannedActions(result.actions)
                val summary = "${result.summary} ($executedCount steps dispatched)"
                logAction(command, "CLOUD_PLANNER", summary, result.latencyMs, true)
                _pillState.value = PillUiState(
                    mode = PillVisualMode.IDLE,
                    headline = "Cloud Done",
                    detail = summary,
                    lastLatencyMs = result.latencyMs
                )
            }

            is CommandResult.NeedsPermission -> {
                logAction(command, "NEEDS_PERMISSION", result.reason, 0L, false)
                _pillState.value = PillUiState(
                    mode = PillVisualMode.IDLE,
                    headline = "Permission Needed",
                    detail = result.reason
                )
            }

            is CommandResult.Error -> {
                logAction(command, "ERROR", result.message, 0L, false)
                _pillState.value = PillUiState(
                    mode = PillVisualMode.IDLE,
                    headline = "Error",
                    detail = result.message
                )
            }
        }

        return result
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
}
