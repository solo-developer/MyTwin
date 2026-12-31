package com.mytwin

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.mytwin.capture.Channel
import com.mytwin.history.SmsHistory

/**
 * The edition on Google Play. SMS and reading open chats are left out completely, not switched off:
 * Google Play checks what an app contains. See docs/play-release.md before adding anything here.
 */
object Edition {
    /** Teams and Viber need a check on a real phone first, and then a place in the consent screen and privacy policy. Viber's rules also restrict AI tools. */
    val channels: Set<Channel> = Channel.entries.toSet() - setOf(Channel.SMS, Channel.TEAMS, Channel.VIBER)

    /** Whether the accessibility service is part of this edition. */
    val readsOpenChats = false

    /** Whether the user must agree to how data is used before MyTwin reads or stores anything. */
    val needsConsent = true

    /** Whether the user can allow exact alarms. */
    val asksForExactTiming = true

    /** Whether an away note may send replies without a tap. Chat apps forbid it, and Google Play could object. */
    const val canAutoSend = false

    const val BATTERY_WHY = "Some phones stop apps to save battery. Find MyTwin in the list and allow it."

    @Suppress("UNUSED_PARAMETER") // The personal edition needs it.
    fun smsHistory(context: Context): SmsHistory? = null

    /** The system's list. Asking directly needs a permission that Google Play restricts. */
    @Suppress("UNUSED_PARAMETER")
    fun batterySettings(context: Context) = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
}
