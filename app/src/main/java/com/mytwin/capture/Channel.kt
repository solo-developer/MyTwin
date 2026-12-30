package com.mytwin.capture

import android.content.Context
import android.provider.Telephony

/** A messaging platform MyTwin can read. Adding a platform starts with a new entry here. */
enum class Channel(val label: String, val packages: Set<String>) {
    /** The package is whichever app the user picked as the default SMS app. */
    SMS("SMS", emptySet()),
    WHATSAPP("WhatsApp", setOf("com.whatsapp", "com.whatsapp.w4b")),
    MESSENGER("Messenger", setOf("com.facebook.orca")),
    INSTAGRAM("Instagram", setOf("com.instagram.android"));

    companion object {
        fun forPackage(packageName: String, defaultSmsPackage: String?): Channel? =
            entries.firstOrNull { packageName in it.packages }
                ?: SMS.takeIf { packageName == defaultSmsPackage }

        fun defaultSmsPackage(context: Context): String? =
            Telephony.Sms.getDefaultSmsPackage(context)
    }
}
