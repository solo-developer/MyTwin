package com.mytwin.history

import com.mytwin.capture.Channel
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/** Reads chats from Facebook's and Instagram's "Download your information" JSON files. */
object MetaJsonParser {
    // Written by the app itself, not by a person.
    private val automatic = Regex(
        """^(.* sent an attachment\.|.*reacted .* to your message ?|liked a message|.* (called you|missed (your|a) (call|video call))\.?|you (called|missed a) .*|the video call ended\.?|you sent an attachment\.|.*unsent a message\.?)$""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(content: String, channel: Channel): ImportedChat {
        val root = try {
            Json.parseToJsonElement(content) as? JsonObject
        } catch (_: SerializationException) {
            null
        }
        val messages = root?.get("messages") as? JsonArray
            ?: throw ImportException("This isn't a ${channel.label} chat file.")

        // Encrypted Messenger chats are exported separately, with other field names and clean text.
        val encryptedFormat = root.containsKey("threadName") || messages.any { it is JsonObject && it.containsKey("senderName") }
        fun JsonElement?.str(): String? =
            (this as? JsonPrimitive)?.contentOrNull?.let { if (encryptedFormat) it else fixEncoding(it) }

        val lines = messages.mapNotNull { it as? JsonObject }.mapNotNull { m ->
            val unsent = ((m["isUnsent"] ?: m["is_unsent"]) as? JsonPrimitive)?.booleanOrNull == true
            val sender = (m["sender_name"] ?: m["senderName"]).str()
            val text = (m["content"] ?: m["text"]).str()?.trim()
            val time = ((m["timestamp_ms"] ?: m["timestamp"]) as? JsonPrimitive)?.longOrNull
            if (unsent || sender == null || text.isNullOrEmpty() || time == null || automatic.matches(text)) null
            else ImportedLine(sender, text, time)
        }.sortedBy { it.timestamp }

        val participants = (root["participants"] as? JsonArray).orEmpty().mapNotNull {
            if (it is JsonObject) it["name"].str() else it.str()
        }.ifEmpty { lines.map { it.sender }.distinct() }
        val title = (root["title"] ?: root["threadName"]).str()?.takeIf { it.isNotBlank() }
            ?: participants.joinToString()
        return ImportedChat(channel, title, participants, lines)
    }

    /** Joins message_1.json, message_2.json, ... of one conversation. */
    fun join(parts: List<ImportedChat>): ImportedChat = parts.first().copy(
        participants = parts.flatMap { it.participants }.distinct(),
        lines = parts.flatMap { it.lines }.sortedBy { it.timestamp },
    )

    /** These files store each UTF-8 byte as its own character, which garbles emoji and most scripts. */
    fun fixEncoding(text: String): String {
        if (text.none { it.code in 0x80..0xff } || text.any { it.code > 0xff }) return text
        val fixed = String(text.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
        return if ('\ufffd' in fixed) text else fixed
    }
}
