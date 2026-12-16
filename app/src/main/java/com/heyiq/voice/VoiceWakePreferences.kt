package com.heyiq.voice

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists the one-time always-on "Hey iQ" Voice Wake toggle and whether battery
 * optimization exemption has already been prompted once.
 */
class VoiceWakePreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _isVoiceWakeEnabled = MutableStateFlow(isEnabled())
    val isVoiceWakeEnabled: StateFlow<Boolean> = _isVoiceWakeEnabled.asStateFlow()

    fun isEnabled(): Boolean {
        return prefs.getBoolean(KEY_VOICE_WAKE_ENABLED, false)
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VOICE_WAKE_ENABLED, enabled).apply()
        _isVoiceWakeEnabled.value = enabled
    }

    fun hasPromptedBatteryOptimization(): Boolean {
        return prefs.getBoolean(KEY_BATTERY_OPT_PROMPTED, false)
    }

    fun markBatteryOptimizationPrompted() {
        prefs.edit().putBoolean(KEY_BATTERY_OPT_PROMPTED, true).apply()
    }

    companion object {
        private const val PREFS_NAME = "hey_iq_prefs"
        private const val KEY_VOICE_WAKE_ENABLED = "voice_wake_enabled"
        private const val KEY_BATTERY_OPT_PROMPTED = "battery_opt_prompted"
    }
}
