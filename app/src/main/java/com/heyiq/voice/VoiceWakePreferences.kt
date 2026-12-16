package com.heyiq.voice

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists the always-on "Hey iQ" voice wake preference (defaults to true so users
 * never have to re-enable it on every launch or reboot).
 */
class VoiceWakePreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _isVoiceWakeEnabled = MutableStateFlow(readEnabled())
    val isVoiceWakeEnabled: StateFlow<Boolean> = _isVoiceWakeEnabled.asStateFlow()

    fun isEnabled(): Boolean = readEnabled()

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VOICE_WAKE_ENABLED, enabled).apply()
        _isVoiceWakeEnabled.value = enabled
    }

    private fun readEnabled(): Boolean {
        return prefs.getBoolean(KEY_VOICE_WAKE_ENABLED, DEFAULT_VOICE_WAKE_ENABLED)
    }

    companion object {
        private const val PREFS_NAME = "hey_iq_prefs"
        private const val KEY_VOICE_WAKE_ENABLED = "voice_wake_enabled"
        private const val DEFAULT_VOICE_WAKE_ENABLED = true
    }
}
