package com.mytwin

import android.content.Context
import com.mytwin.capture.Channel
import com.mytwin.history.SmsHistory

/**
 * The edition on Google Play. SMS and reading open chats are left out completely, not switched off:
 * Google Play checks what an app contains. See docs/play-release.md before adding anything here.
 */
object Edition {
    /**
     * No SMS: Google Play allows it only for a few uses, and drafting replies isn't one. No Viber: its rules restrict
     * AI tools, and Google Play refuses apps that use a service against its terms.
     * The consent screen and privacy policy must name every app listed here.
     */
    val channels: Set<Channel> = Channel.entries.toSet() - setOf(Channel.SMS, Channel.VIBER)

    /** Whether the accessibility service is part of this edition. */
    val readsOpenChats = false

    /** Whether the user must agree to how data is used before MyTwin reads or stores anything. */
    val needsConsent = true

    /** Whether the user can allow exact alarms. */
    val asksForExactTiming = true

    /** Whether an away note may send replies without a tap. Google Play wants the user to confirm what is sent, and WhatsApp forbids it. */
    const val canAutoSend = false

    @Suppress("UNUSED_PARAMETER") // The personal edition needs it.
    fun smsHistory(context: Context): SmsHistory? = null
}
