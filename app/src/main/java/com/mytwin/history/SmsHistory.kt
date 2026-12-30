package com.mytwin.history

data class SmsRow(val id: Long, val text: String, val fromMe: Boolean, val timestamp: Long)

/** The phone's own SMS store. Only the personal edition can read it. */
interface SmsHistory {
    /** Notifications don't say which number wrote, so find the message that was just stored. */
    fun findThread(text: String, around: Long): Long?

    /** Oldest first. */
    fun read(threadId: Long, limit: Int = 1000): List<SmsRow>
}
