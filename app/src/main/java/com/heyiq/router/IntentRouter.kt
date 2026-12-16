package com.heyiq.router

import com.heyiq.agent.CloudPlannerClient
import kotlin.system.measureTimeMillis

/**
 * Hybrid Edge + Cloud Intent Router.
 * Delegates local natural-language intents, hardware control, app launches, and offline Q&A
 * to LocalAiEngine (<50ms), escalating only multi-step cross-app workflows to CloudPlannerClient.
 */
class IntentRouter(
    private val localAiEngine: LocalAiEngine,
    private val cloudPlannerClient: CloudPlannerClient
) {
    suspend fun route(
        rawCommand: String,
        uiTreeJson: String = "[]"
    ): CommandResult {
        val command = rawCommand.trim()
        if (command.isEmpty()) {
            return CommandResult.Error("Please say or type a command.")
        }

        localAiEngine.process(command)?.let { return it }

        var result: CommandResult = CommandResult.Error("I couldn't handle that right now.")
        val elapsed = measureTimeMillis {
            val plan = cloudPlannerClient.planActions(
                userPrompt = command,
                uiTreeJson = uiTreeJson
            )
            result = CommandResult.CloudPlanned(
                summary = plan.summary,
                actions = plan.actions,
                latencyMs = 0L
            )
        }
        return when (val r = result) {
            is CommandResult.CloudPlanned -> r.copy(latencyMs = elapsed)
            else -> r
        }
    }
}
