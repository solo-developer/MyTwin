package com.mytwin.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WritingHabitsTest {
    @Test fun measuresRealMessages() {
        val h = WritingHabits.of(listOf("ok", "yep 6", "haha 😂", "See you there.", "wait..."))!!
        assertEquals(7, h.typicalLength)
        assertEquals(14, h.longestUsual)
        assertEquals(20, h.fullStopPercent)
        assertEquals(80, h.lowercaseStartPercent)
        assertEquals(20, h.emojiPercent)
        assertFalse(h.usesLongDashes)
        assertTrue(h.describe().contains("at most 14"))
    }

    @Test fun handlesScriptsWithoutCaseAndTooFewMessages() {
        val h = WritingHabits.of(List(5) { "म आउँछु।" })!!
        assertNull(h.lowercaseStartPercent)
        assertEquals(100, h.fullStopPercent)
        assertNull(WritingHabits.of(List(4) { "ok" }))
    }

    @Test fun removesLongDashes() = listOf(
        "Sure — see you at 6" to "Sure, see you at 6", "ok—6 then" to "ok, 6 then", "Nice! — on my way" to "Nice! on my way",
        "come 5–6pm" to "come 5–6pm", "yes – later" to "yes, later", "well-known" to "well-known", "wait —" to "wait",
    ).forEach { (before, after) -> assertEquals(after, WritingHabits.withoutLongDashes(before)) }
}
