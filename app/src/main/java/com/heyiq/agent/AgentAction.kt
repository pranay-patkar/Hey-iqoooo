package com.heyiq.agent

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed class AgentAction {
    @Serializable
    @SerialName("tap_node")
    data class TapNode(
        val resourceId: String? = null,
        val text: String? = null
    ) : AgentAction()

    @Serializable
    @SerialName("type_text")
    data class TypeText(
        val resourceId: String? = null,
        val hintOrText: String? = null,
        val value: String
    ) : AgentAction()

    @Serializable
    @SerialName("scroll")
    data class Scroll(
        val forward: Boolean = true
    ) : AgentAction()

    @Serializable
    @SerialName("open_app")
    data class OpenApp(
        val packageName: String
    ) : AgentAction()

    @Serializable
    @SerialName("system_toggle")
    data class SystemToggle(
        val target: String,
        val enabled: Boolean
    ) : AgentAction()

    @Serializable
    @SerialName("reply")
    data class Reply(
        val message: String
    ) : AgentAction()

    @Serializable
    @SerialName("done")
    data class Done(
        val summary: String
    ) : AgentAction()
}
