package com.mytwin.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DraftReplyTest {
    private val good = """{"intent":"plan","urgency":"low","draft":"Yes!","alternatives":["a","b"],"missingInfo":[],"extra":1}"""

    private class Scripted(vararg val answers: () -> String) : AiProvider {
        var calls = 0
        override suspend fun completeJson(request: AiRequest) = answers[calls++]()
    }

    @Test fun toneKeepsWhatWasTyped() {
        assertEquals("yes, but after 6\nMake it shorter.", Tone.SHORTER.with(" yes, but after 6 "))
        assertEquals("Make it shorter.", Tone.SHORTER.with(" "))
    }

    @Test fun retriesMalformedAnswerOnce() {
        val p = Scripted({ "not json" }, { good })
        assertEquals("Yes!", runBlocking { p.draftReply("s", "u") }.draft)
        assertEquals(2, p.calls)
    }

    @Test fun givesUpAfterSecondBadAnswer() {
        val p = Scripted({ "{}" }, { good.replace("Yes!", " ") })
        val e = assertThrows(AiException::class.java) { runBlocking { p.draftReply("s", "u") } }
        assertEquals(AiException.Kind.BAD_OUTPUT, e.kind)
        assertEquals(2, p.calls)
    }

    @Test fun doesNotRetryOtherErrors() {
        val p = Scripted({ throw AiException(AiException.Kind.BAD_KEY, "no") })
        assertThrows(AiException::class.java) { runBlocking { p.draftReply("s", "u") } }
        assertEquals(1, p.calls)
    }
}
