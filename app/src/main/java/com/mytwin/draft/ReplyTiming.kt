package com.mytwin.draft

import com.mytwin.data.ChatLine
import com.mytwin.data.Source

/** Suggests when a reply would normally go out, from how the user answered this person before. */
object ReplyTiming {
    private const val SECOND = 1000L
    private const val MINUTE = 60 * SECOND
    private const val HOUR = 60 * MINUTE

    /** Android delays exact alarms to at least this. */
    private const val SHORTEST = 5 * SECOND
    private const val CHARS_PER_SECOND = 3
    private const val MIN_REPLIES = 5
    private const val RECENT_REPLIES = 50

    /** Screen-read times are estimates, and MyTwin's own sends would feed back into the result. */
    private val exact = setOf(Source.SMS, Source.IMPORT)

    /** The median time the user takes to answer, or null with too little history. */
    fun usualGap(newestFirst: List<ChatLine>): Long? {
        val gaps = newestFirst.map { it.message }.groupBy { it.identityId }.values.flatMap { chat ->
            chat.zipWithNext { newer, older ->
                val gap = newer.timestamp - older.timestamp
                val isReply = newer.fromMe && !older.fromMe && newer.source in exact && older.source in exact
                // Longer than this is a night's sleep or a new conversation, not a reply.
                if (isReply && gap in 0..3 * HOUR) newer.timestamp to gap else null
            }.filterNotNull()
        }.sortedByDescending { it.first }.take(RECENT_REPLIES).map { it.second }.sorted()
        return if (gaps.size < MIN_REPLIES) null else gaps[gaps.size / 2]
    }

    /** How long from now to wait, rounded to what [label] says. Never less than typing [reply] takes. */
    fun suggest(usualGap: Long?, reply: String, sinceMessage: Long): Long {
        val typing = maxOf(SHORTEST, reply.length * SECOND / CHARS_PER_SECOND)
        val wait = maxOf(typing, (usualGap ?: 0) - maxOf(sinceMessage, 0))
        return if (wait < MINUTE - 3 * SECOND) (wait + 4 * SECOND) / (5 * SECOND) * (5 * SECOND)
        else maxOf(MINUTE, (wait + MINUTE / 2) / MINUTE * MINUTE)
    }

    fun label(wait: Long): String {
        if (wait < MINUTE) return "${wait / SECOND} sec"
        val hours = wait / HOUR
        val minutes = wait % HOUR / MINUTE
        return listOfNotNull("$hours hr".takeIf { hours > 0 }, "$minutes min".takeIf { minutes > 0 }).joinToString(" ")
    }
}
