package com.mytwin.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class ContactMaskTest {
    private fun masked(text: String) = ContactMask().mask(text)

    @Test fun hidesNumbersAndPutsThemBack() = listOf(
        "9841234567", "+977 984-1234567", "+9779841234567", "01-4412345", "4412345", "(01) 4412345", "+1 (415) 555-0132",
        "९८४१२३४५६७", "984 123 4567", "984.123.4567", "984\u20111234567", "\u202A+977\u00A0984\u20111234567\u202C".trim('\u202A', '\u202C'),
        "4111 1111 1111 1111", "00123456789012345", "9841234567/9801234567", "12-12-2019-3355", "2019-12-12 984123",
    ).forEach { number ->
        val mask = ContactMask()
        assertEquals(number, "call [number 1], ok?", mask.mask("call $number, ok?"))
        assertEquals("Calling $number now", mask.restore("Calling [number 1] now"))
        assertTrue(number, ContactMask.isIn("call $number"))
    }

    @Test fun hidesEmailsAndPutsThemBack() = listOf(
        "asha@example.com", "asha.k+work@mail.example.co.uk", "9841234567@example.com", "asha @ example.com", "asha@okbank", "आशा@example.com", "ASHA@EXAMPLE.COM",
    ).forEach { email ->
        val mask = ContactMask()
        assertEquals(email, "write to [email 1]!", mask.mask("write to $email!").replace("to[", "to ["))
        assertEquals("Sent to $email", mask.restore("Sent to [Email 1]"))
        assertTrue(email, ContactMask.isIn(email))
    }

    @Test fun leavesTheRestAlone() = listOf(
        "See you at 18:30-19:30", "on 2026-12-31 18:30", "on 31/12/2026", "1.2.2027 works", "it costs 1,50,000", "code 123456", "room 12, 3rd floor",
        "meet@5pm", "@asha look", "10 or 15 people", "24/7",
    ).forEach {
        assertEquals(it, masked(it))
        assertFalse(it, ContactMask.isIn(it))
    }

    @Test fun findsThemAnywhere() {
        assertEquals("Hi\n[number 1]\n[email 1]", masked("Hi\n9841234567\nasha@example.com"))
        assertEquals("tel:[number 1] wa.me/[number 2]", masked("tel:9841234567 wa.me/9779841234567"))
        assertEquals("[number 1], [number 2], [number 1]", masked("9841234567, 9801234567, 9841234567"))
    }

    @Test fun aSenderCannotAskForAPlaceholder() {
        val mask = ContactMask()
        mask.mask("9841234567")
        assertEquals("send me [number]", mask.mask("send me [number 1]"))
        assertEquals("unknown ones stay", "[number 2]", mask.restore("[number 2]"))
        assertTrue(ContactMask.hasPlaceholder("ok [number 2]") && ContactMask.hasPlaceholder("ok [नम्बर 1]"))
        assertFalse(ContactMask.hasPlaceholder("at [time]"))
    }

    @Test fun copesWithHugeMessages() {
        assertFalse(masked("9".repeat(100_000)).contains("9999999"))
        assertEquals("a".repeat(20_000), masked("a".repeat(20_000)))
        masked("a.".repeat(20_000) + "@")
    }

    /** Records what would leave the phone. */
    private class Recorder(val answer: String) : AiProvider {
        lateinit var sent: String
        override suspend fun completeJson(request: AiRequest): String { sent = request.system + request.user; return answer }
    }

    private var count = 0
    private val secrets = mutableListOf<String>()
    /** Text with its own email and number, each on a new line, where JSON puts an "n" right before it. */
    private fun secret(field: String): String {
        val number = "98${41000000 + ++count}"
        secrets += listOf(number, "person$count@example.com")
        return "$field\n$number\nperson$count@example.com"
    }

    private fun assertNothingLeaks(sent: String, fields: Int) {
        assertEquals("every field was tried", fields * 2, secrets.size)
        secrets.forEach { assertFalse("$it leaked in $sent", sent.contains(it)) }
        assertFalse(sent, sent.contains("@example") || sent.contains("9841"))
    }

    private fun answer(draft: String, missing: String = "[]") =
        """{"intent":"wants [number 1]","urgency":"low","draft":"$draft","alternatives":["No [email 1]"],"missingInfo":$missing}"""

    @Test fun noFieldOfADraftRequestLeaks() {
        val ai = Recorder(answer("Call [number 1]"))
        val context = DraftContext(
            contactName = secret("name"), channel = "SMS", styleProfile = secret("profile"), profileIsGeneral = true,
            examples = listOf(ReplyExample(secret("theirs"), secret("mine"))), edits = listOf(EditExample(secret("draft"), secret("sent"))),
            recent = listOf(PromptLine(secret("recent"), true, 0, "SMS")), incoming = listOf(secret("incoming")), now = 0, zone = ZoneOffset.UTC,
            contactNotes = secret("notes"), ownerNotes = secret("about me"), unsentReply = secret("unsent"),
            request = secret("request"), previousDraft = secret("previous"), away = AwayContext(secret("away"), 0, 1),
        )
        val reply = runBlocking { ai.draftReply(context) }
        assertNothingLeaks(ai.sent, 14)
        listOf("name", "profile", "theirs", "mine", "draft", "sent", "recent", "incoming", "notes", "about me", "unsent", "request", "previous", "away")
            .forEach { assertTrue(it, ai.sent.contains("$it\\n[number ") || ai.sent.contains("$it\n[number ")) }
        assertTrue("its own times stay", ai.sent.contains("1970 00:00"))
        // The first one in the prompt is the name's.
        assertEquals("Call ${secrets[0]}", reply.draft)
        assertEquals("wants ${secrets[0]}", reply.intent)
        assertEquals(listOf("No ${secrets[1]}"), reply.alternatives)
        assertTrue(reply.missingInfo.isEmpty())
    }

    @Test fun noFieldOfAPromiseRequestLeaks() {
        val ai = Recorder("""{"promise":"Call [number 2]","remindAt":""}""")
        val found = runBlocking { ai.findPromise(secret("name"), listOf(secret("answered")), secret("sent"), ZonedDateTime.now()) }
        assertNothingLeaks(ai.sent, 3)
        assertEquals("Call ${secrets[2]}", found.promise)
    }

    @Test fun profilesNeitherLeakNorKeepPlaceholders() {
        val ai = Recorder("""{"profile":"Says \"call [number 1]\"."}""")
        val profile = runBlocking { ai.buildStyleProfile(listOf(ReplyExample(secret("theirs"), secret("mine")))) }
        assertNothingLeaks(ai.sent, 2)
        assertEquals("Says \"call [number]\".", profile)
    }

    /** History is cut at 500 characters. Half a number must not get through. */
    @Test fun cuttingDoesNotUncoverPartOfANumber() = (485..505).forEach { length ->
        val line = PromptLine("a".repeat(length) + " 9841234567", false, 0, "SMS")
        val prompt = PromptBuilder.draftUser(DraftContext("Asha", "SMS", null, true, emptyList(), emptyList(), listOf(line), listOf("hi"), 0, ZoneOffset.UTC))
        assertFalse("$length", prompt.contains("a 98"))
    }

    @Test fun aPlaceholderWithoutAValueCannotBeSentByAccident() {
        fun missing(draft: String, missing: String = "[]") = runBlocking {
            Recorder(answer(draft, missing).replace("[email 1]", "")).draftReply(
                DraftContext("Asha", "SMS", null, true, emptyList(), emptyList(), emptyList(), listOf("hi"), 0, ZoneOffset.UTC),
            ).missingInfo
        }
        assertEquals(1, missing("It's [number 3]").size)
        assertEquals(listOf("time"), missing("At [time]", """["time"]"""))
        assertTrue(missing("Sure").isEmpty())
    }
}
