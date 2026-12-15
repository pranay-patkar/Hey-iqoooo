package com.heyiq.router

import com.heyiq.agent.AgentAction
import com.heyiq.hardware.ExecutionTier

sealed class CommandResult {
    data class LocalExecuted(
        val summary: String,
        val tier: ExecutionTier,
        val latencyMs: Long
    ) : CommandResult()

    data class CloudPlanned(
        val summary: String,
        val actions: List<AgentAction>,
        val latencyMs: Long
    ) : CommandResult()

    data class NeedsPermission(
        val reason: String,
        val settingsAction: String
    ) : CommandResult()

    data class Error(
        val message: String,
        val cause: Throwable? = null
    ) : CommandResult()
}
