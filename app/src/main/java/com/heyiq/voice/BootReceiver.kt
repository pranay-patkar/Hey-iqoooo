package com.heyiq.voice

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.heyiq.overlay.FloatingPillService

/**
 * Automatically restarts FloatingPillService and always-on "Hey iQ" wake detection
 * after device reboot or app update when voice_wake_enabled is true.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val prefs = VoiceWakePreferences(context)
        if (!prefs.isEnabled()) return

        val hasOverlay = Settings.canDrawOverlays(context)
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (hasOverlay && hasMic) {
            runCatching { FloatingPillService.start(context) }
        }
    }
}
