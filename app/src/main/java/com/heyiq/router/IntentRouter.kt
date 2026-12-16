package com.heyiq.router

import com.heyiq.ai.LocalToolAgent
import com.heyiq.ai.ToolExecutionResult

/**
 * Pure on-device LLM intent router powered by LocalToolAgent (Qwen 2.5 0.5B Instruct via MediaPipe).
 * Zero hardcoded keyword rules and zero fake offline fallbacks.
 */
class IntentRouter(
    private val localToolAgent: LocalToolAgent
) {
    suspend fun routeWithMeta(rawCommand: String): ToolExecutionResult {
        val command = rawCommand.trim()
        if (command.isEmpty()) {
            return ToolExecutionResult(
                commandResult = CommandResult.Error("Please say or type a command.")
            )
        }
        return localToolAgent.process(command)
    }

    suspend fun route(
        rawCommand: String,
        @Suppress("UNUSED_PARAMETER") uiTreeJson: String = "[]"
    ): CommandResult {
        return routeWithMeta(rawCommand).commandResult
    }
}
