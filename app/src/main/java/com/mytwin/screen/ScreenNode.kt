package com.mytwin.screen

import com.mytwin.capture.Channel
import kotlinx.serialization.Serializable

/** A plain copy of one on-screen element, so chat readers can be unit-tested without Android. */
@Serializable
data class ScreenNode(
    val className: String = "",
    val viewId: String? = null,
    val text: String? = null,
    val description: String? = null,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val children: List<ScreenNode> = emptyList(),
) {
    val width get() = right - left

    /** The part after "id/", e.g. "message_text". */
    val shortId get() = viewId?.substringAfter("id/")

    fun walk(): Sequence<ScreenNode> = sequence {
        yield(this@ScreenNode)
        children.forEach { yieldAll(it.walk()) }
    }

    fun find(shortId: String): ScreenNode? = walk().firstOrNull { it.shortId == shortId }
    fun has(shortId: String): Boolean = find(shortId) != null
}

data class ScreenMessage(val text: String, val fromMe: Boolean)

data class ScreenChat(
    val channel: Channel,
    val contactName: String,
    val isGroup: Boolean,
    val messages: List<ScreenMessage>,
)

sealed interface ReadResult {
    data class Chat(val chat: ScreenChat) : ReadResult
    /** Another screen of the app, such as the chat list. */
    data object NotAChat : ReadResult
    /** Looks like a chat, but not one we can read reliably. Nothing may be saved. */
    data class Unrecognized(val reason: String) : ReadResult
}

interface ChatScreenReader {
    fun read(root: ScreenNode): ReadResult
}
