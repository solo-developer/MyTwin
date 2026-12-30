package com.mytwin.draft

import com.mytwin.ai.ReplyExample
import com.mytwin.capture.Channel
import com.mytwin.data.ChatLine
import com.mytwin.data.Source
import com.mytwin.data.StoredMessage
import com.mytwin.history.LinkSuggester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StyleProfilerTest {
    private fun line(text: String, me: Boolean, chat: Long = 1) =
        ChatLine(StoredMessage(identityId = chat, text = text, fromMe = me, timestamp = 0, source = Source.SMS), Channel.SMS)

    @Test fun pairsRepliesWithinOneChatOnly() {
        // Newest first. The WhatsApp message (chat 2) must not look like the SMS reply's question.
        val lines = listOf(line("sms reply", true, 1), line("whatsapp msg", false, 2), line("sms question", false, 1))
        assertEquals(listOf(ReplyExample("sms question", "sms reply")), StyleProfiler.replyPairs(lines))
    }

    @Test fun prefersRepliesToSimilarMessages() {
        val filler = (1..30).flatMap { listOf(line("reply $it!", true), line("topic$it", false)) }
        val lines = filler + listOf(line("yep 6 works", true), line("dinner on friday?", false))
        val picked = StyleProfiler.pickExamples(lines, listOf("Dinner friday again?"), 10)
        assertEquals("yep 6 works", picked.first().mine)
        assertEquals(10, picked.size)
    }

    @Test fun suggestsLinksOnWholeNamesOnly() {
        assertTrue(LinkSuggester.mayBeSame("Asha", "Asha Rai"))
        assertTrue(LinkSuggester.mayBeSame("José Díaz 🌸", "jose diaz"))
        assertFalse(LinkSuggester.mayBeSame("Ash", "Asha"))
        assertFalse(LinkSuggester.mayBeSame("Asha Rai", "Ben Rai"))
        assertFalse(LinkSuggester.mayBeSame("🌸", "🌸"))
    }
}
