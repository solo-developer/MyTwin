package com.mytwin.history

import com.mytwin.capture.Channel
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Reads the text file WhatsApp makes with Chat > Export chat, in its many regional formats. */
object WhatsAppExportParser {
    // "31/12/2025, 9:15 pm - Asha: Hi" on Android, "[31/12/2025, 21:15:02] Asha: Hi" on iPhone.
    private val header = Regex(
        """^[\u200e\u200f]?\[?(\d{1,4})[/.\-](\d{1,2})[/.\-](\d{1,4}),?\s+(\d{1,2})[:.](\d{2})(?:[:.](\d{2}))?\s*([AaPp])?\.?\s?[Mm]?\.?(?:\]\s*|\s+[-–]\s+)(.*)$""",
    )
    private val invisible = Regex("""[\u200e\u200f\u202a-\u202e]""")
    private val skipped = Regex(
        """^(<.*omitted>|(image|video|audio|sticker|gif|document|contact card) omitted|.*\(file attached\)|<attached: .*>|this message was deleted\.?|you deleted this message\.?|null|missed (voice|video) call.*|waiting for this message.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val editedMark = Regex("""\s*<This message was edited>\s*$""", RegexOption.IGNORE_CASE)

    private class Raw(val a: Int, val b: Int, val c: Int, val hour: Int, val minute: Int, val second: Int, var body: String)

    fun parse(fileName: String, content: String, zone: ZoneId, dayFirstDefault: Boolean): ImportedChat {
        val raws = mutableListOf<Raw>()
        for (line in content.lineSequence()) {
            val m = header.find(line.normalizeDigitsAndSpaces())
            if (m == null) {
                // A continuation of a multi-line message.
                raws.lastOrNull()?.let { it.body += "\n" + line }
                continue
            }
            val g = m.groupValues
            var hour = g[4].toInt()
            when (g[7].lowercase()) {
                "p" -> if (hour < 12) hour += 12
                "a" -> if (hour == 12) hour = 0
            }
            raws += Raw(g[1].toInt(), g[2].toInt(), g[3].toInt(), hour, g[5].toInt(), g[6].toIntOrNull() ?: 0, g[8])
        }
        if (raws.isEmpty()) throw ImportException("This doesn't look like a WhatsApp chat export.")

        val yearFirst = raws.any { it.a > 31 }
        val dayFirst = when {
            yearFirst -> false
            raws.any { it.a > 12 } -> true
            raws.any { it.b > 12 } -> false
            else -> guessDayFirst(raws, dayFirstDefault)
        }
        val lines = raws.mapNotNull { r ->
            // Lines without "Name: " are notices such as "Messages are end-to-end encrypted".
            val split = r.body.indexOf(": ")
            if (split <= 0) return@mapNotNull null
            val sender = r.body.substring(0, split).replace(invisible, "").trim()
            val text = r.body.substring(split + 2).replace(invisible, "").replace(editedMark, "").trim()
            if (text.isEmpty() || skipped.matches(text)) return@mapNotNull null
            val date = r.date(yearFirst, dayFirst) ?: return@mapNotNull null
            ImportedLine(sender, text, date.atZone(zone).toInstant().toEpochMilli())
        }
        if (lines.isEmpty()) throw ImportException("No text messages found in this export.")

        val participants = lines.map { it.sender }.distinct()
        val title = fileName.substringAfterLast('/').removeSuffix(".zip").removeSuffix(".txt")
            .removePrefix("WhatsApp Chat with ").removePrefix("WhatsApp Chat - ").trim()
        return ImportedChat(Channel.WHATSAPP, title, participants, lines)
    }

    /** When every date reads both ways, the right order is the one that never goes back in time. */
    private fun guessDayFirst(raws: List<Raw>, default: Boolean): Boolean {
        fun isOrdered(dayFirst: Boolean) =
            raws.mapNotNull { it.date(false, dayFirst)?.toLocalDate() }.zipWithNext().all { (x, y) -> x <= y }
        val asDay = isOrdered(true)
        val asMonth = isOrdered(false)
        return if (asDay == asMonth) default else asDay
    }

    private fun Raw.date(yearFirst: Boolean, dayFirst: Boolean): LocalDateTime? = try {
        val (y, mo, d) = when {
            yearFirst -> Triple(a, b, c)
            dayFirst -> Triple(c, b, a)
            else -> Triple(c, a, b)
        }
        LocalDate.of(if (y < 100) 2000 + y else y, mo, d).atTime(hour, minute, second)
    } catch (_: DateTimeException) {
        null
    }

    private fun String.normalizeDigitsAndSpaces(): String = buildString(length) {
        for (ch in this@normalizeDigitsAndSpaces) {
            append(
                when {
                    ch == '\u202f' || ch == '\u00a0' -> ' '
                    ch.isDigit() -> Character.digit(ch, 10).digitToChar()
                    else -> ch
                },
            )
        }
    }
}
