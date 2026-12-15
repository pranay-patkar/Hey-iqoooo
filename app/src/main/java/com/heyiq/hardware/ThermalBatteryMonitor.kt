package com.heyiq.hardware

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ThermalSnapshot(
    val temperatureCelsius: Float = 36.5f,
    val batteryLevelPercent: Int = 80,
    val isCharging: Boolean = false,
    val thresholdCelsius: Float = 42.0f,
    val isSimulatedOverride: Boolean = false
) {
    val isAlertTriggered: Boolean
        get() = temperatureCelsius >= thresholdCelsius

    val recommendedAction: String
        get() = when {
            !isAlertTriggered -> "Nominal thermal envelope"
            isCharging && temperatureCelsius >= 44.0f ->
                "Bypass charging + step refresh rate down"
            isCharging ->
                "Trigger bypass charging & cap background sync"
            temperatureCelsius >= 44.0f ->
                "Trim background RAM, dim 15% & step refresh rate down"
            else ->
                "Trim background RAM & drop display brightness 15%"
        }
}

class ThermalBatteryMonitor(
    private val context: Context,
    initialThresholdCelsius: Float = 42.0f
) {
    private val _thermalState = MutableStateFlow(
        ThermalSnapshot(thresholdCelsius = initialThresholdCelsius)
    )
    val thermalState: StateFlow<ThermalSnapshot> = _thermalState.asStateFlow()

    private var isRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null || intent.action != Intent.ACTION_BATTERY_CHANGED) return
            updateFromIntent(intent)
        }
    }

    fun startMonitoring() {
        if (isRegistered) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val stickyIntent = ContextCompat.registerReceiver(
            context,
            batteryReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isRegistered = true
        stickyIntent?.let(::updateFromIntent)
    }

    fun stopMonitoring() {
        if (!isRegistered) return
        runCatching { context.unregisterReceiver(batteryReceiver) }
        isRegistered = false
    }

    fun setThreshold(thresholdCelsius: Float) {
        _thermalState.value = _thermalState.value.copy(thresholdCelsius = thresholdCelsius)
    }

    fun simulateThermalAlert(simulatedTempCelsius: Float = 43.0f) {
        _thermalState.value = _thermalState.value.copy(
            temperatureCelsius = simulatedTempCelsius,
            isSimulatedOverride = true
        )
    }

    fun clearSimulation() {
        _thermalState.value = _thermalState.value.copy(isSimulatedOverride = false)
        val stickyIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        stickyIntent?.let(::updateFromIntent)
    }

    private fun updateFromIntent(intent: Intent) {
        val current = _thermalState.value
        val rawTempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 365)
        val tempCelsius = rawTempTenths / 10f
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val percent = if (level >= 0) ((level * 100f) / scale).toInt() else current.batteryLevelPercent
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        _thermalState.value = current.copy(
            temperatureCelsius = if (current.isSimulatedOverride) current.temperatureCelsius else tempCelsius,
            batteryLevelPercent = percent,
            isCharging = charging
        )
    }
}
