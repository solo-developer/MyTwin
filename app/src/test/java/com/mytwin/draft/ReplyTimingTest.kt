package com.mytwin.draft

import com.mytwin.capture.Channel
import com.mytwin.data.ChatLine
import com.mytwin.data.Source
import com.mytwin.data.StoredMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyTimingTest {
    private val min = 60_000L

    /** One question and answer per gap, a day apart. Newest first. */
    private fun chat(vararg gaps: Long, source: Source = Source.SMS): List<ChatLine> = gaps.flatMapIndexed { i, gap ->
        val at = i * 24 * 60 * min
        listOf(false to at, true to at + gap).map { (me, time) ->
            ChatLine(StoredMessage(identityId = 1, text = "x", fromMe = me, timestamp = time, source = source), Channel.SMS)
        }
    }.sortedByDescending { it.message.timestamp }

    @Test fun usesTheMedianAndIgnoresNights() {
        assertEquals(4 * min, ReplyTiming.usualGap(chat(2 * min, 3 * min, 4 * min, 5 * min, 170 * min)))
        assertEquals(4 * min, ReplyTiming.usualGap(chat(2 * min, 3 * min, 4 * min, 5 * min, 6 * min, 600 * min)))
    }

    @Test fun needsEnoughRealTimes() {
        assertNull(ReplyTiming.usualGap(chat(min, min, min, min)))
        assertNull(ReplyTiming.usualGap(chat(min, min, min, min, min, min, source = Source.SCREEN)))
    }

    @Test fun countsTheTimeAlreadyPassedButNeverBeatsTyping() {
        assertEquals(4 * min, ReplyTiming.suggest(4 * min, "ok", 0))
        assertEquals(min, ReplyTiming.suggest(4 * min, "ok", 3 * min))
        assertEquals(5_000L, ReplyTiming.suggest(4 * min, "ok", 60 * min))
        assertEquals(5_000L, ReplyTiming.suggest(null, "ok", 0))
        assertEquals(20_000L, ReplyTiming.suggest(null, "a".repeat(60), 0))
        assertEquals(2 * min, ReplyTiming.suggest(null, "a".repeat(360), 0))
    }

    @Test fun labels() = listOf(5_000L to "5 sec", 55_000L to "55 sec", min to "1 min", 60 * min to "1 hr", 65 * min to "1 hr 5 min")
        .forEach { (ms, text) -> assertEquals(text, ReplyTiming.label(ms)) }
}
