package com.mytwin.capture

import android.content.Context
import android.provider.Telephony

/** A messaging platform MyTwin can read. Adding a platform starts with a new entry here. */
enum class Channel(
    val label: String,
    val packages: Set<String>,
    /** Its rules, or those of a workplace, may forbid this use: off until the user switches it on, and never answered without a tap. */
    val needsCare: Boolean = false,
) {
    /** The package is whichever app the user picked as the default SMS app. */
    SMS("SMS", emptySet()),
    WHATSAPP("WhatsApp", setOf("com.whatsapp", "com.whatsapp.w4b")),
    MESSENGER("Messenger", setOf("com.facebook.orca")),
    INSTAGRAM("Instagram", setOf("com.instagram.android")),
    TEAMS("Teams", setOf("com.microsoft.teams"), needsCare = true),
    VIBER("Viber", setOf("com.viber.voip"), needsCare = true);

    companion object {
        /** Chat apps whose past chats can be imported, and whose open chat can be read or is meant to be. */
        val withHistory = listOf(WHATSAPP, MESSENGER, INSTAGRAM)

        fun forPackage(packageName: String, defaultSmsPackage: String?): Channel? =
            entries.firstOrNull { packageName in it.packages }
                ?: SMS.takeIf { packageName == defaultSmsPackage }

        fun defaultSmsPackage(context: Context): String? =
            Telephony.Sms.getDefaultSmsPackage(context)
    }
}
