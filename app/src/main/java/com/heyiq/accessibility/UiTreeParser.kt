package com.heyiq.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CompactUiNode(
    val id: Int,
    val pkg: String,
    val resId: String? = null,
    val text: String? = null,
    val desc: String? = null,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val bounds: String
)

/**
 * Converts a live Android AccessibilityNodeInfo hierarchy into a compact,
 * token-efficient JSON payload suitable for fast cloud LLM tool-calling.
 */
object UiTreeParser {
    private val compactJson = Json {
        encodeDefaults = false
        explicitNulls = false
    }

    fun parseToNodes(
        root: AccessibilityNodeInfo?,
        maxNodes: Int = 80
    ): List<CompactUiNode> {
        if (root == null) return emptyList()
        val nodes = mutableListOf<CompactUiNode>()
        traverse(root, nodes, maxNodes)
        return nodes
    }

    fun parseToJson(root: AccessibilityNodeInfo?, maxNodes: Int = 80): String {
        return compactJson.encodeToString(parseToNodes(root, maxNodes))
    }

    private fun traverse(
        node: AccessibilityNodeInfo,
        out: MutableList<CompactUiNode>,
        maxNodes: Int
    ) {
        if (out.size >= maxNodes) return

        val text = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val desc = node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val resId = node.viewIdResourceName?.trim()?.takeIf { it.isNotEmpty() }
        val isInteractive = node.isClickable || node.isEditable || node.isCheckable

        if (isInteractive || text != null || desc != null) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            out.add(
                CompactUiNode(
                    id = out.size,
                    pkg = node.packageName?.toString().orEmpty(),
                    resId = resId,
                    text = text?.take(80),
                    desc = desc?.take(80),
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    bounds = "${rect.left},${rect.top},${rect.right},${rect.bottom}"
                )
            )
        }

        for (i in 0 until node.childCount) {
            if (out.size >= maxNodes) break
            val child = node.getChild(i) ?: continue
            traverse(child, out, maxNodes)
        }
    }
}
