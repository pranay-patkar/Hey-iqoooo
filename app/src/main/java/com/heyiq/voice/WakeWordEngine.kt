package com.heyiq.voice

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

interface WakeWordEngine {
    val isActive: StateFlow<Boolean>
    val wakeEvents: SharedFlow<Long>
    fun start()
    fun stop()
    fun triggerSimulatedWake()
}

/**
 * Offline "Hey iQ" wake-word listener stub.
 * Ready to bind an on-device AudioRecord + lightweight keyword spotter (e.g. Vosk / ONNX KWS).
 */
class OfflineWakeWordEngine : WakeWordEngine {
    private val _isActive = MutableStateFlow(false)
    override val isActive: StateFlow<Boolean> = _isActive.asStateFlow()

    private val _wakeEvents = MutableSharedFlow<Long>(extraBufferCapacity = 4)
    override val wakeEvents: SharedFlow<Long> = _wakeEvents.asSharedFlow()

    override fun start() {
        // TODO: Open 16kHz mono AudioRecord loop and run quantized on-device "Hey iQ" KWS model
        _isActive.value = true
    }

    override fun stop() {
        // TODO: Release AudioRecord and stop background KWS coroutine
        _isActive.value = false
    }

    override fun triggerSimulatedWake() {
        _wakeEvents.tryEmit(System.currentTimeMillis())
    }
}
