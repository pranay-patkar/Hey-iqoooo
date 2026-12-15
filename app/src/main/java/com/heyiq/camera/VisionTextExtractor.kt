package com.heyiq.camera

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.heyiq.agent.AgentOrchestrator
import com.heyiq.router.CommandResult
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class VisionExtractionResult(
    val extractedText: String,
    val routedOutcome: CommandResult? = null
)

/**
 * Extracts text from captured camera frames via on-device ML Kit Text Recognition
 * and routes structured bills, notes, or schedules directly to AgentOrchestrator.
 */
class VisionTextExtractor(
    private val orchestrator: AgentOrchestrator
) {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun extractTextFromBitmap(bitmap: Bitmap): String =
        suspendCancellableCoroutine { continuation ->
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (continuation.isActive) {
                        continuation.resume(visionText.text.trim())
                    }
                }
                .addOnFailureListener {
                    if (continuation.isActive) {
                        continuation.resume("")
                    }
                }
        }

    suspend fun extractAndRoute(
        bitmap: Bitmap,
        userInstruction: String = "Summarize scanned bill or schedule"
    ): VisionExtractionResult {
        val text = extractTextFromBitmap(bitmap)
        if (text.isBlank()) {
            return VisionExtractionResult(
                extractedText = "",
                routedOutcome = CommandResult.Error("No readable text detected in captured frame.")
            )
        }
        // TODO: Add structured parser for receipts (totals/dates) and calendar schedules
        val combinedPrompt = "$userInstruction: ${text.take(360)}"
        val outcome = orchestrator.handleCommand(combinedPrompt)
        return VisionExtractionResult(
            extractedText = text,
            routedOutcome = outcome
        )
    }
}
