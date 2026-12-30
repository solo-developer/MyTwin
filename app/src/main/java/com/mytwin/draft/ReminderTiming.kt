package com.mytwin.draft

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** When to remind the user. Never at night. */
object ReminderTiming {
    private const val MINUTE = 60 * 1000L
    private const val HOUR = 60 * MINUTE
    private const val NIGHT = 22
    private const val MORNING = 8
    private const val MAX_DAYS = 60L

    /** For a message that came at [messageAt] and has no answer yet. */
    fun unanswered(messageAt: Long, afterHours: Int, urgent: Boolean, zone: ZoneId): Long =
        awake(messageAt + if (urgent) 30 * MINUTE else afterHours * HOUR, zone)

    /** [at], or the next morning if that is at night. */
    fun awake(at: Long, zone: ZoneId): Long = Instant.ofEpochMilli(at).atZone(zone).awake().ms

    /**
     * For a promise. [asked] is the local time the AI answered, or empty if there was none in the message.
     * Null if it is too far away to be worth a reminder.
     */
    fun promise(asked: String, now: ZonedDateTime): Long? {
        val time = try {
            LocalDateTime.parse(asked.trim()).atZone(now.zone)
        } catch (_: DateTimeException) {
            null
        }
        if (time == null || !time.isAfter(now)) {
            val evening = now.with(LocalTime.of(19, 0))
            return (if (evening.isBefore(now.plusHours(2))) now.plusDays(1).with(LocalTime.of(10, 0)) else evening).ms
        }
        if (time.isAfter(now.plusDays(MAX_DAYS))) return null
        if (!time.isNight) return time.ms
        // The evening before the night, because the morning after it may be too late.
        val evening = (if (time.hour >= NIGHT) time else time.minusDays(1)).with(LocalTime.of(NIGHT - 1, 30))
        return (if (evening.isAfter(now)) evening else time.awake()).ms
    }

    private val ZonedDateTime.isNight get() = hour >= NIGHT || hour < MORNING
    private val ZonedDateTime.ms get() = toInstant().toEpochMilli()
    private fun ZonedDateTime.awake(): ZonedDateTime =
        if (!isNight) this else (if (hour >= NIGHT) plusDays(1) else this).with(LocalTime.of(MORNING, 0))
}
