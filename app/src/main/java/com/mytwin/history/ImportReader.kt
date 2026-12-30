package com.mytwin.history

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.mytwin.capture.Channel
import java.io.InputStream
import java.time.ZoneId
import java.time.format.DateTimeFormatterBuilder
import java.time.chrono.IsoChronology
import java.time.format.FormatStyle
import java.util.Locale
import java.util.zip.ZipInputStream

/** Finds the one-to-one chats in whatever file the user shared or picked. */
class ImportReader(private val resolver: ContentResolver) {

    fun read(uris: List<Uri>, jsonChannel: Channel?): List<ImportedChat> {
        val found = mutableListOf<ImportedChat>()
        var groups = 0
        for (uri in uris) {
            val name = displayName(uri)
            val stream = resolver.openInputStream(uri) ?: continue
            stream.use {
                val chats = when {
                    name.endsWith(".zip", true) -> readZip(name, it, jsonChannel)
                    name.endsWith(".json", true) -> listOf(MetaJsonParser.parse(text(it), jsonChannel ?: Channel.MESSENGER))
                    name.endsWith(".txt", true) -> listOf(whatsApp(name, text(it)))
                    // WhatsApp shares photos and voice notes along with the chat.
                    else -> emptyList()
                }
                found += chats.filterNot { c -> c.isGroup.also { if (it) groups++ } }
            }
        }
        val usable = found.filter { it.lines.isNotEmpty() && it.participants.size == 2 }
        if (usable.isEmpty()) {
            throw ImportException(
                if (groups > 0) "Only group chats found. MyTwin works with one-to-one chats."
                else "No one-to-one chat found. Export the chat from WhatsApp, or pick a JSON download from Facebook or Instagram.",
            )
        }
        // Style and context come from recent messages, and very long histories would fill memory.
        return usable.map { it.copy(lines = it.lines.takeLast(MAX_LINES)) }.sortedByDescending { it.lines.last().timestamp }
    }

    private fun readZip(zipName: String, stream: InputStream, jsonChannel: Channel?): List<ImportedChat> {
        val chats = mutableListOf<ImportedChat>()
        val jsonParts = mutableMapOf<String, MutableList<ImportedChat>>()
        ZipInputStream(stream).use { zip ->
            while (true) {
                val path = zip.nextEntry?.name ?: break
                val file = path.substringAfterLast('/')
                when {
                    file.endsWith(".txt", true) && (file == "_chat.txt" || file.startsWith("WhatsApp", true)) ->
                        // iPhone exports call every chat "_chat.txt"; the zip has the name.
                        chats += whatsApp(if (file == "_chat.txt") zipName else file, text(zip))
                    file.matches(Regex("""message_\d+\.json""")) || (file.endsWith(".json", true) && "/" !in path) -> {
                        val channel = jsonChannel ?: if ("instagram" in path) Channel.INSTAGRAM else Channel.MESSENGER
                        val part = runCatching { MetaJsonParser.parse(text(zip), channel) }.getOrNull() ?: continue
                        val key = if ("/" in path) path.substringBeforeLast('/') else path
                        jsonParts.getOrPut(key) { mutableListOf() } += part.copy(lines = part.lines.takeLast(MAX_LINES))
                    }
                }
            }
        }
        return chats + jsonParts.values.map(MetaJsonParser::join)
    }

    private fun whatsApp(name: String, content: String): ImportedChat {
        val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
            FormatStyle.SHORT, null, IsoChronology.INSTANCE, Locale.getDefault(),
        )
        val dayFirst = pattern.indexOf('d') < pattern.indexOf('M')
        return WhatsAppExportParser.parse(name, content, ZoneId.systemDefault(), dayFirst)
    }

    /** Reads up to [MAX_BYTES], so a damaged or hostile zip can't exhaust memory. */
    private fun text(stream: InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) throw ImportException("This file is too large to import.")
        }
        return out.toString("UTF-8").removePrefix("\ufeff")
    }

    private fun displayName(uri: Uri): String =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment.orEmpty()

    private companion object {
        const val MAX_LINES = 5000
        const val MAX_BYTES = 60 * 1024 * 1024
    }
}
