package com.heyiq.accessibility

import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class RecordedMacroStep(
    val packageName: String,
    val resourceId: String?,
    val text: String?,
    val contentDescription: String?,
    val action: String = "CLICK"
)

/**
 * "Show Once, Automate Forever" macro recorder.
 * Strips brittle screen coordinates and retains resilient package + resourceId + text selectors.
 */
class MacroRecorder {
    private val json = Json { encodeDefaults = true }

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _capturedSteps = MutableStateFlow<List<RecordedMacroStep>>(emptyList())
    val capturedSteps: StateFlow<List<RecordedMacroStep>> = _capturedSteps.asStateFlow()

    fun startRecording() {
        _capturedSteps.value = emptyList()
        _isRecording.value = true
    }

    fun stopRecordingAndSerialize(): String {
        _isRecording.value = false
        return json.encodeToString(_capturedSteps.value)
    }

    fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!_isRecording.value) return
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) return

        val source = event.source ?: return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == "com.heyiq") return

        val step = RecordedMacroStep(
            packageName = pkg,
            resourceId = source.viewIdResourceName,
            text = source.text?.toString()?.take(60),
            contentDescription = source.contentDescription?.toString()?.take(60),
            action = "CLICK"
        )
        // TODO: Add deduplication and text-input capture for TYPE_VIEW_TEXT_CHANGED events
        _capturedSteps.value = _capturedSteps.value + step
    }
}
