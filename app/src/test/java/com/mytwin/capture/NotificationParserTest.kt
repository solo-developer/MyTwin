package com.mytwin.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationParserTest {
    private fun raw(
        title: String? = "Asha", text: String? = "Hi", messages: List<RawMessage> = emptyList(),
        reply: Boolean = true, summary: Boolean = false, group: Boolean = false,
        conversationTitle: String? = null, ownName: String? = "You", chatId: String? = "chat-1",
    ) = RawNotification(
        Channel.WHATSAPP, "com.whatsapp", chatId, title, text, 100, summary, group, conversationTitle,
        ownName, messages, reply,
    )

    @Test fun readsStructuredMessagesInOrder() {
        val chat = NotificationParser.parse(
            raw(messages = listOf(RawMessage("Asha", "Hi", 1), RawMessage(null, "Hey", 2), RawMessage("Asha", "Free?", 3))),
        )!!
        assertEquals("Asha", chat.contactName)
        assertEquals("WHATSAPP:chat-1:Asha", chat.key)
        assertEquals(listOf(false, true, false), chat.messages.map { it.fromMe })
        assertFalse(chat.isGroup)
    }

    @Test fun fallsBackToTitleAndText() {
        val chat = NotificationParser.parse(raw(title = "Asha (3 messages)", chatId = null))!!
        assertEquals("Asha", chat.contactName)
        assertEquals("WHATSAPP::Asha", chat.key)
        assertEquals("Hi", chat.messages.single().text)
    }

    @Test fun ignoresStatusNoticesAndSummaries() {
        assertNull(NotificationParser.parse(raw(title = "WhatsApp", text = "Checking for new messages", reply = false)))
        assertNull(NotificationParser.parse(raw(summary = true)))
        assertNull(NotificationParser.parse(raw(text = "  ")))
    }

    @Test fun ignoresRefreshCausedByOwnReply() {
        assertNull(NotificationParser.parse(raw(messages = listOf(RawMessage("Asha", "Hi", 1), RawMessage(null, "Yo", 2)))))
        assertNull(NotificationParser.parse(raw(messages = listOf(RawMessage("Asha", "Hi", 1), RawMessage("You", "Yo", 2)))))
    }

    @Test fun sameIdButDifferentPeopleStaySeparate() {
        val a = NotificationParser.parse(raw(title = "Asha"))!!
        val b = NotificationParser.parse(raw(title = "Ben"))!!
        assertFalse(a.key == b.key)
    }

    @Test fun marksGroups() {
        val flagged = NotificationParser.parse(
            raw(messages = listOf(RawMessage("Asha", "Hi", 1)), group = true, conversationTitle = "Family (2 messages)"),
        )!!
        assertTrue(flagged.isGroup)
        assertEquals("Family", flagged.contactName)
        val twoSenders = raw(messages = listOf(RawMessage("Asha", "Hi", 1), RawMessage("Ben", "Yo", 2)))
        assertTrue(NotificationParser.parse(twoSenders)!!.isGroup)
    }

    @Test fun mapsPackagesToChannels() {
        assertEquals(Channel.WHATSAPP, Channel.forPackage("com.whatsapp.w4b", null))
        assertEquals(Channel.SMS, Channel.forPackage("com.any.sms", "com.any.sms"))
        assertNull(Channel.forPackage("com.bank.app", "com.any.sms"))
    }
}

class SensitiveFilterTest {
    @Test fun catchesCodes() = listOf(
        "Your OTP is 482913", "G-482913 is your Google verification code", "Use 482 913 as your login code",
        "123456 is your code. Don't share it",
    ).forEach { assertTrue(it, SensitiveFilter.looksLikeOneTimeCode(it)) }

    @Test fun allowsNormalMessages() = listOf(
        "See you at 1830", "It costs 25000 now", "What's the wifi password?", "Call me on 9841234567",
        "Can you verify the address?", "Happy 2026!",
    ).forEach { assertFalse(it, SensitiveFilter.looksLikeOneTimeCode(it)) }
}
