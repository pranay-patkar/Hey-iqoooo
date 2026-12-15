package com.heyiq.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Core Android AccessibilityService powering live UI tree inspection,
 * gesture dispatch (tap/type/scroll), and zero-code macro recording.
 */
class HeyIqAccessibilityService : AccessibilityService() {

    val macroRecorder: MacroRecorder = MacroRecorder()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        macroRecorder.onAccessibilityEvent(event)
    }

    override fun onInterrupt() {
        // No-op: service remains available for subsequent UI loops
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun dumpActiveWindowTreeJson(maxNodes: Int = 80): String {
        val root = rootInActiveWindow ?: return "[]"
        return UiTreeParser.parseToJson(root, maxNodes)
    }

    fun tapNodeBySelector(resourceId: String? = null, text: String? = null): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findNode(root, resourceId, text) ?: return false

        if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        val rect = Rect()
        target.getBoundsInScreen(rect)
        return dispatchTapGesture(rect.exactCenterX(), rect.exactCenterY())
    }

    fun typeTextIntoNode(resourceId: String? = null, hintOrText: String? = null, value: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findNode(root, resourceId, hintOrText) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scrollActiveScreen(forward: Boolean = true): Boolean {
        val metrics = resources.displayMetrics
        val centerX = metrics.widthPixels / 2f
        val startY = if (forward) metrics.heightPixels * 0.72f else metrics.heightPixels * 0.28f
        val endY = if (forward) metrics.heightPixels * 0.28f else metrics.heightPixels * 0.72f

        val path = Path().apply {
            moveTo(centerX, startY)
            lineTo(centerX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 260L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun toggleQuickSettingTile(tileLabel: String): Boolean {
        // TODO: Open quick settings shade via GLOBAL_ACTION_QUICK_SETTINGS and tap matching tile node
        val opened = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        if (!opened) return false
        return tapNodeBySelector(text = tileLabel)
    }

    private fun dispatchTapGesture(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun findNode(
        root: AccessibilityNodeInfo,
        resourceId: String?,
        text: String?
    ): AccessibilityNodeInfo? {
        if (!resourceId.isNullOrBlank()) {
            val matches = root.findAccessibilityNodeInfosByViewId(resourceId)
            if (!matches.isNullOrEmpty()) return matches.first()
        }
        if (!text.isNullOrBlank()) {
            val matches = root.findAccessibilityNodeInfosByText(text)
            if (!matches.isNullOrEmpty()) return matches.first()
        }
        return null
    }

    companion object {
        @Volatile
        var instance: HeyIqAccessibilityService? = null
            private set

        fun isRunning(): Boolean = instance != null
    }
}
