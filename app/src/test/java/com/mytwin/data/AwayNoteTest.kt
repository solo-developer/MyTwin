package com.mytwin.data

import com.mytwin.Edition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AwayNoteTest {
    private fun at(day: Int, hour: Int, minute: Int = 0) = ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, ZoneId.of("Asia/Kathmandu"))
    private fun ms(time: ZonedDateTime) = time.toInstant().toEpochMilli()

    @Test fun endsLaterToday() = assertEquals(ms(at(30, 16, 30)), usualEnd(16 * 60 + 30, at(30, 9)))

    @Test fun canRunPastMidnight() = assertEquals(ms(at(31, 6)), usualEnd(6 * 60, at(30, 22)))

    /** At 17:00, "until 16:00" must not quietly mean tomorrow. */
    @Test fun asksWhenTheEndHasPassed() {
        assertNull(usualEnd(16 * 60, at(30, 17)))
        assertNull(usualEnd(16 * 60, at(30, 16)))
        assertEquals(ms(at(31, 16)), nextTime(16 * 60, at(30, 17)))
    }

    @Test fun sendsAloneOnlyWhereAllowedAndWithOwnText() {
        val note = AwayNote(1, "College", "I'm in college", mode = AwayMode.SEND_AI, ownText = "In college")
        assertEquals(if (Edition.canAutoSend) AwayMode.SEND_AI else AwayMode.DRAFT, note.activeMode)
        assertEquals(AwayMode.DRAFT, note.copy(ownText = " ").activeMode)
    }
}
