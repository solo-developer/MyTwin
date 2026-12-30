package com.mytwin.capture

/** One line inside a messaging notification. [sender] is null when the phone's owner wrote it. */
data class RawMessage(val sender: String?, val text: String, val timestamp: Long)

/** The parts of a notification we use, free of Android types so parsing can be unit-tested. */
data class RawNotification(
    val channel: Channel,
    val packageName: String,
    /** Stable per chat when the app provides one (shortcut id or tag). */
    val chatId: String?,
    val title: String?,
    val text: String?,
    val postedAt: Long,
    val isGroupSummary: Boolean = false,
    val isGroupConversation: Boolean = false,
    val conversationTitle: String? = null,
    val ownName: String? = null,
    val messages: List<RawMessage> = emptyList(),
    val hasReplyAction: Boolean = false,
)

data class ChatMessage(val text: String, val fromMe: Boolean, val timestamp: Long)

data class IncomingChat(
    val key: String,
    val channel: Channel,
    val packageName: String,
    val contactName: String,
    val isGroup: Boolean,
    val messages: List<ChatMessage>,
)

object NotificationParser {
    /** WhatsApp appends a counter such as "Asha (3 messages)". */
    private val counterSuffix = Regex("""\s*\(\d+\s+\D+\)\s*$""")

    /** Returns null for anything that is not a chat message from someone else. */
    fun parse(raw: RawNotification): IncomingChat? {
        if (raw.isGroupSummary) return null
        // Chat apps also post status notices ("Checking for new messages", backups, calls).
        // Real messages carry either structured messages or an inline reply action.
        if (raw.messages.isEmpty() && !raw.hasReplyAction) return null

        val messages = if (raw.messages.isNotEmpty()) {
            raw.messages
                .filter { it.text.isNotBlank() }
                .map { ChatMessage(it.text.trim(), isOwner(it.sender, raw.ownName), it.timestamp) }
        } else {
            val text = raw.text?.trim().orEmpty()
            if (text.isEmpty()) emptyList() else listOf(ChatMessage(text, false, raw.postedAt))
        }
        // The newest line being ours means the notification was refreshed by our own reply.
        if (messages.isEmpty() || messages.last().fromMe) return null

        val otherSenders = raw.messages.mapNotNull { it.sender }
            .filterNot { isOwner(it, raw.ownName) }
            .distinct()
        val isGroup = raw.isGroupConversation || otherSenders.size > 1
        val name = when {
            isGroup -> raw.conversationTitle ?: raw.title
            else -> otherSenders.singleOrNull() ?: raw.title
        }?.replace(counterSuffix, "")?.trim()
        if (name.isNullOrEmpty()) return null

        return IncomingChat(
            // The name is part of the key because some apps reuse ids between chats, and a reply
            // must never reach the wrong person.
            key = "${raw.channel.name}:${raw.chatId.orEmpty()}:$name",
            channel = raw.channel,
            packageName = raw.packageName,
            contactName = name,
            isGroup = isGroup,
            messages = messages,
        )
    }

    private fun isOwner(sender: String?, ownName: String?) =
        sender == null || (ownName != null && sender == ownName)
}
