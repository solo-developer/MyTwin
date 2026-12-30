package com.mytwin.history

import com.mytwin.capture.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class ImportParserTest {
    private fun wa(text: String, dayFirst: Boolean = true) =
        WhatsAppExportParser.parse("WhatsApp Chat with Asha Rai.txt", text, ZoneOffset.UTC, dayFirst)
    private fun ImportedChat.times() = lines.map { Instant.ofEpochMilli(it.timestamp).toString() }

    @Test fun androidFormatWithMultilineAndNotices() {
        val c = wa(
            """
            25/12/2025, 09:15 - Messages and calls are end-to-end encrypted.
            25/12/2025, 09:15 - Asha Rai: Merry Christmas!
            Are you home?
            25/12/2025, 21:05 - Niraj: Yes: come over <This message was edited>
            25/12/2025, 21:06 - Asha Rai: <Media omitted>
            """.trimIndent(),
        )
        assertEquals("Asha Rai", c.title)
        assertEquals(listOf("Asha Rai", "Niraj"), c.participants)
        assertEquals(listOf("Merry Christmas!\nAre you home?", "Yes: come over"), c.lines.map { it.text })
        assertEquals(listOf("2025-12-25T09:15:00Z", "2025-12-25T21:05:00Z"), c.times())
    }

    @Test fun usFormatWithNarrowSpaceAndAmPm() {
        val c = wa("12/25/25, 9:15\u202fPM - A: hi\n12/26/25, 12:01\u202fAM - B: yo")
        assertEquals(listOf("2025-12-25T21:15:00Z", "2025-12-26T00:01:00Z"), c.times())
    }

    @Test fun iphoneAndDottedAndYearFirstFormats() {
        assertEquals(listOf("2025-12-25T21:15:02Z"), wa("[25/12/2025, 21:15:02] A: hi").times())
        assertEquals(listOf("2025-12-25T21:15:00Z"), wa("25.12.25, 21:15 - A: hi").times())
        assertEquals(listOf("2025-12-25T21:15:00Z"), wa("2025-12-25, 21:15 - A: hi").times())
        assertEquals(listOf("2025-12-25T21:15:00Z"), wa("25/12/2025, 9:15 p.m. - A: hi").times())
    }

    @Test fun ambiguousDatesUseTimeOrderThenDefault() {
        // Only month-first keeps these in order: 2 January, then 1 February.
        val text = "01/02/2025, 10:00 - A: x\n02/01/2025, 10:00 - B: y"
        assertEquals("2025-01-02T10:00:00Z", wa(text).times().first())
        assertEquals("2025-02-01T10:00:00Z", wa("01/02/2025, 10:00 - A: x", dayFirst = true).times().first())
        assertEquals("2025-01-02T10:00:00Z", wa("01/02/2025, 10:00 - A: x", dayFirst = false).times().first())
    }

    @Test fun otherDigitsAndGroupsAndWrongFiles() {
        assertEquals(listOf("2025-12-25T21:15:00Z"), wa("२५/१२/२०२५, २१:१५ - A: नमस्ते").times())
        assertTrue(wa("25/12/2025, 21:15 - A: x\n25/12/2025, 21:15 - B: x\n25/12/2025, 21:15 - C: x").isGroup)
        assertThrows(ImportException::class.java) { wa("just some notes\nabout nothing") }
    }

    @Test fun metaDownloadFixesEncodingAndSkipsAutomaticText() {
        fun garble(s: String) = String(s.toByteArray(), Charsets.ISO_8859_1).map { if (it.code > 127) "\\u%04x".format(it.code) else it }.joinToString("")
        val json = """{"participants":[{"name":"Asha"},{"name":"Me"}],"title":"Asha","messages":[
            {"sender_name":"Me","timestamp_ms":3000,"content":"${garble("नमस्ते 😀")}"},
            {"sender_name":"Asha","timestamp_ms":2000,"content":"Asha sent an attachment."},
            {"sender_name":"Asha","timestamp_ms":1500,"photos":[]},
            {"sender_name":"Asha","timestamp_ms":1000,"content":"hello"}]}"""
        val c = MetaJsonParser.parse(json, Channel.MESSENGER)
        assertEquals(listOf("hello", "नमस्ते 😀"), c.lines.map { it.text })
        assertFalse(c.isGroup)
    }

    @Test fun metaEncryptedChatFormat() {
        val json = """{"participants":["Asha","Me"],"threadName":"Asha_12","messages":[
            {"isUnsent":false,"senderName":"Asha","text":"café?","timestamp":1000,"type":"text"},
            {"isUnsent":true,"senderName":"Asha","text":"oops","timestamp":2000,"type":"text"}]}"""
        val c = MetaJsonParser.parse(json, Channel.MESSENGER)
        assertEquals(listOf("café?"), c.lines.map { it.text })
        assertEquals(listOf("Asha", "Me"), c.participants)
        assertThrows(ImportException::class.java) { MetaJsonParser.parse("[1]", Channel.INSTAGRAM) }
    }
}
