package com.mytwin.data

import com.mytwin.Edition
import kotlinx.serialization.Serializable
import java.time.LocalTime
import java.time.ZonedDateTime

/** What happens when someone writes while an away note is on. Only DRAFT exists where [Edition.canAutoSend] is false. */
enum class AwayMode {
    DRAFT,
    /** The user's own text goes out by itself, once per person. The AI's draft still waits for a tap. */
    SEND_TEXT,
    /** The AI's reply goes out by itself, or the user's own text if that reply should be checked first. */
    SEND_AI,
}

/** Something people should know for a few hours, such as "I'm in college". Kept to be switched on again another day. */
@Serializable
data class AwayNote(
    /** 0 until it is saved. */
    val id: Long = 0,
    val name: String = "",
    /** What the AI may tell people. */
    val text: String = "",
    /** When it usually ends, in minutes since midnight. */
    val endMinute: Int = 16 * 60,
    val mode: AwayMode = AwayMode.DRAFT,
    /** Sent word for word by the automatic modes. */
    val ownText: String = "",
) {
    /** What really happens, whatever was saved. */
    val activeMode: AwayMode get() = if (Edition.canAutoSend && ownText.isNotBlank()) mode else AwayMode.DRAFT
}

@Serializable
data class ActiveAway(
    val noteId: Long,
    val since: Long,
    val until: Long,
    /** Earlier than [since] if this note took over from another one: to the user it is one absence. */
    val recapFrom: Long = since,
)

/** An absence that is over, kept until the user has gone through what happened in it. */
@Serializable
data class EndedAway(
    val name: String,
    val from: Long,
    val endedAt: Long,
    /** The user has been told, so a restart must not tell them again. */
    val announced: Boolean = false,
)

/** A note that is on. [since] also tells one stretch of being away from the next. */
data class Away(val note: AwayNote, val since: Long, val until: Long)

/** The next time the clock shows this, so always within 24 hours. */
fun nextTime(minuteOfDay: Int, now: ZonedDateTime = ZonedDateTime.now()): Long {
    val today = now.with(LocalTime.of(minuteOfDay / 60, minuteOfDay % 60))
    return (if (today.isAfter(now)) today else today.plusDays(1)).toInstant().toEpochMilli()
}

/**
 * When a note switched on now ends by itself, or null if the user has to say: its usual end has
 * passed for today, and running until tomorrow is not what they mean.
 */
fun usualEnd(minuteOfDay: Int, now: ZonedDateTime = ZonedDateTime.now()): Long? =
    nextTime(minuteOfDay, now).takeIf { it - now.toInstant().toEpochMilli() <= 12 * 60 * 60 * 1000L }
