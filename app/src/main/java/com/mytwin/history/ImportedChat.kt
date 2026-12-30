package com.mytwin.history

import com.mytwin.capture.Channel

data class ImportedLine(val sender: String, val text: String, val timestamp: Long)

/** A one-to-one or group chat read from an export file, before we know which side is the user. */
data class ImportedChat(
    val channel: Channel,
    val title: String,
    val participants: List<String>,
    val lines: List<ImportedLine>,
) {
    val isGroup get() = participants.size > 2
}

class ImportException(message: String) : Exception(message)
