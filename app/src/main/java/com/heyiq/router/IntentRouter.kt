package com.heyiq.router

import com.heyiq.ai.HybridAiBrain
import com.heyiq.ai.ToolExecutionResult

/**
 * Universal intent router powered by HybridAiBrain (fast Gemini 2.5 Flash online + local Qwen fallback).
 */
class IntentRouter(
    private val hybridAiBrain: HybridAiBrain
) {
    suspend fun routeWithMeta(rawCommand: String): ToolExecutionResult {
        val command = rawCommand.trim()
        if (command.isEmpty()) {
            return ToolExecutionResult(
                commandResult = CommandResult.Error("Please say or type a command.")
            )
        }
        return hybridAiBrain.process(command)
    }

    suspend fun route(
        rawCommand: String,
        @Suppress("UNUSED_PARAMETER") uiTreeJson: String = "[]"
    ): CommandResult {
        return routeWithMeta(rawCommand).commandResult
    }
}
