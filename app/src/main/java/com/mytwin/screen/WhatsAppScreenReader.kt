package com.mytwin.screen

import com.mytwin.capture.Channel

/**
 * Reads an open WhatsApp chat by view id. The ids are from general knowledge of WhatsApp's layout
 * and must be checked against a masked layout saved from the real app.
 */
object WhatsAppScreenReader : ChatScreenReader {
    private const val CONTACT_NAME = "conversation_contact_name"
    private const val MESSAGE_TEXT = "message_text"
    private const val BUBBLE_TIME = "date"
    /** Delivery ticks. Only our own messages have them. */
    private const val TICKS = "status"
    private const val GROUP_SENDER = "name_in_group"

    override fun read(root: ScreenNode): ReadResult {
        val name = root.find(CONTACT_NAME)?.text?.trim()
        if (name.isNullOrEmpty()) return ReadResult.NotAChat
        val isGroup = root.walk().any { it.shortId?.startsWith(GROUP_SENDER) == true }

        val messages = mutableListOf<ScreenMessage>()
        for (bubble in bubbles(root)) {
            val text = bubble.find(MESSAGE_TEXT)?.text?.trim().orEmpty()
            if (text.isEmpty()) continue
            val hasTicks = bubble.has(TICKS)
            val side = BubbleSide.isFromMe(bubble, root)
            // Ticks and position must not disagree. A wrong guess would teach the wrong tone.
            if (side != null && side != hasTicks) {
                return ReadResult.Unrecognized("Delivery ticks and bubble position disagree")
            }
            messages += ScreenMessage(text, fromMe = hasTicks)
        }
        if (messages.isEmpty() && !root.has("entry")) {
            return ReadResult.Unrecognized("Chat header found, but no messages or text box")
        }
        return ReadResult.Chat(ScreenChat(Channel.WHATSAPP, name, isGroup, messages))
    }

    /** The smallest elements holding exactly one message text and its time. */
    private fun bubbles(node: ScreenNode): List<ScreenNode> {
        val inner = node.children.flatMap(::bubbles)
        if (inner.isNotEmpty()) return inner
        val texts = node.walk().count { it.shortId == MESSAGE_TEXT }
        return if (texts == 1 && node.has(BUBBLE_TIME)) listOf(node) else emptyList()
    }
}
