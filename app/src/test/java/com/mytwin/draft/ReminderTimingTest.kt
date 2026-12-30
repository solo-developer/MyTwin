package com.mytwin.draft

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderTimingTest {
    private val zone = ZoneId.of("Asia/Kathmandu")
    private fun at(day: Int, hour: Int, minute: Int = 0) = ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone)
    private fun ms(time: ZonedDateTime) = time.toInstant().toEpochMilli()
    private fun unanswered(time: ZonedDateTime, urgent: Boolean = false) =
        Instant.ofEpochMilli(ReminderTiming.unanswered(ms(time), 3, urgent, zone)).atZone(zone)
    private fun promise(asked: String, now: ZonedDateTime) = ReminderTiming.promise(asked, now)?.let { Instant.ofEpochMilli(it).atZone(zone) }

    @Test fun waitsTheChosenHoursOrHalfAnHour() {
        assertEquals(at(10, 15, 20), unanswered(at(10, 12, 20)))
        assertEquals(at(10, 12, 50), unanswered(at(10, 12, 20), urgent = true))
    }

    @Test fun neverAtNight() {
        assertEquals(at(10, 21, 59), unanswered(at(10, 18, 59)))
        assertEquals(at(11, 8), unanswered(at(10, 19)))
        assertEquals("past midnight", at(11, 8), unanswered(at(10, 23)))
        assertEquals(at(10, 8), unanswered(at(10, 4, 59)))
        assertEquals(at(10, 8), unanswered(at(10, 5)))
        assertEquals("urgent too", at(11, 8), unanswered(at(10, 23), urgent = true))
        assertEquals("across the new year", ZonedDateTime.of(2027, 1, 1, 8, 0, 0, 0, zone), unanswered(at(31, 21)))
    }

    @Test fun promisesUseTheTimeInTheMessage() {
        assertEquals(at(10, 20), promise("2026-12-10T20:00", at(10, 12)))
        assertEquals(at(12, 9, 30), promise(" 2026-12-12T09:30:00 ", at(10, 12)))
    }

    @Test fun promisesWithoutAUsableTimeComeThisEveningOrTomorrow() {
        assertEquals(at(10, 19), promise("", at(10, 17)))
        assertEquals(at(11, 10), promise("", at(10, 17, 1)))
        assertEquals(at(10, 19), promise("tonight", at(10, 12)))
        assertEquals("already past", at(10, 19), promise("2026-12-10T11:00", at(10, 12)))
    }

    @Test fun promisesForTheNightComeBeforeIt() {
        assertEquals(at(10, 21, 30), promise("2026-12-10T23:00", at(10, 12)))
        assertEquals(at(10, 21, 30), promise("2026-12-11T06:30", at(10, 12)))
        assertEquals("the evening is over", at(11, 8), promise("2026-12-11T06:30", at(10, 21, 45)))
    }

    @Test fun ignoresTimesFarAway() {
        assertNull(promise("2027-12-10T12:00", at(10, 12)))
        assertEquals(ZonedDateTime.of(2027, 2, 1, 12, 0, 0, 0, zone), promise("2027-02-01T12:00", at(10, 12)))
    }
}
