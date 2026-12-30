package com.mytwin

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri
import com.mytwin.capture.Channel
import com.mytwin.history.SmsHistory
import com.mytwin.history.SmsHistoryReader

/** The edition installed by hand. The Play edition has the same object, limited to what Google Play allows. */
object Edition {
    val channels: Set<Channel> = Channel.entries.toSet()

    /** Whether the accessibility service is part of this edition. */
    val readsOpenChats = true

    /** Whether the user must agree to how data is used before MyTwin reads or stores anything. */
    val needsConsent = false

    /** Whether the user can allow exact alarms. False here: this edition always has them. */
    val asksForExactTiming = false

    /** Whether an away note may send replies without a tap. */
    const val canAutoSend = true

    const val BATTERY_WHY = "Some phones stop apps to save battery."

    fun smsHistory(context: Context): SmsHistory? = SmsHistoryReader(context)

    @SuppressLint("BatteryLife") // Without this, drafts stop arriving on some phones.
    fun batterySettings(context: Context) =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
}
