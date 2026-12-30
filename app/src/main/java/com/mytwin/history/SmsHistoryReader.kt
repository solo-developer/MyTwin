package com.mytwin.history

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony.Sms

data class SmsRow(val id: Long, val text: String, val fromMe: Boolean, val timestamp: Long)

/** Reads the phone's own SMS store. RCS chats are not in it. */
class SmsHistoryReader(private val context: Context) {

    fun hasPermission() =
        context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /** Notifications don't say which number wrote, so find the message that was just stored. */
    fun findThread(text: String, around: Long): Long? {
        if (!hasPermission()) return null
        val threads = mutableSetOf<Long>()
        context.contentResolver.query(
            Sms.Inbox.CONTENT_URI, arrayOf(Sms.THREAD_ID, Sms.BODY), "${Sms.DATE} > ?",
            arrayOf((around - WINDOW_MS).toString()), "${Sms.DATE} DESC",
        )?.use { c ->
            while (c.moveToNext()) if (c.getString(1)?.trim() == text.trim()) threads += c.getLong(0)
        }
        // Two people sending the same words at once: better no history than the wrong person's.
        return threads.singleOrNull()
    }

    /** Oldest first. */
    fun read(threadId: Long, limit: Int = 1000): List<SmsRow> {
        if (!hasPermission()) return emptyList()
        val rows = mutableListOf<SmsRow>()
        context.contentResolver.query(
            Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.BODY, Sms.TYPE, Sms.DATE), "${Sms.THREAD_ID} = ?",
            arrayOf(threadId.toString()), "${Sms.DATE} DESC",
        )?.use { c ->
            while (rows.size < limit && c.moveToNext()) {
                val fromMe = when (c.getInt(2)) {
                    Sms.MESSAGE_TYPE_INBOX -> false
                    Sms.MESSAGE_TYPE_SENT, Sms.MESSAGE_TYPE_OUTBOX, Sms.MESSAGE_TYPE_QUEUED -> true
                    else -> continue
                }
                val text = c.getString(1)?.trim().orEmpty()
                if (text.isNotEmpty()) rows += SmsRow(c.getLong(0), text, fromMe, c.getLong(3))
            }
        }
        return rows.asReversed()
    }

    private companion object {
        const val WINDOW_MS = 10 * 60 * 1000L
    }
}
