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

    @Test fun aCodeHidesOnlyItself() {
        val code = RawMessage("Asha", "Your login code is 482913", 2)
        val chat = NotificationParser.parse(raw(messages = listOf(RawMessage("Asha", "Hi", 1), code, RawMessage("Asha", "Free?", 3))))!!
        assertEquals(listOf("Hi", "Free?"), chat.messages.map { it.text })
        assertNull(NotificationParser.parse(raw(messages = listOf(code))))
        assertNull(NotificationParser.parse(raw(text = code.text)))
        // The user answered with a code. Hiding it must not make the chat look unanswered.
        assertNull(NotificationParser.parse(raw(messages = listOf(RawMessage("Asha", "Hi", 1), code.copy(sender = null)))))
    }

    @Test fun dropsReactionsAndKeepsMediaAsContext() {
        val reaction = RawMessage("Asha", "Reacted 👍 to: \"ok\"", 3)
        assertNull(NotificationParser.parse(raw(messages = listOf(RawMessage("Asha", "Hi", 1), RawMessage(null, "ok", 2), reaction))))
        assertNull(NotificationParser.parse(raw(text = reaction.text)))
        val chat = NotificationParser.parse(raw(messages = listOf(RawMessage("Asha", "📷 Photo", 1), RawMessage("Asha", "Nice?", 2))))!!
        assertEquals(listOf(true, false), chat.messages.map { it.isMedia })
    }

    @Test fun mapsPackagesToChannels() {
        assertEquals(Channel.WHATSAPP, Channel.forPackage("com.whatsapp.w4b", null))
        assertEquals(Channel.VIBER, Channel.forPackage("com.viber.voip", null))
        assertEquals(Channel.SMS, Channel.forPackage("com.any.sms", "com.any.sms"))
        assertNull(Channel.forPackage("com.bank.app", "com.any.sms"))
    }
}

class PlaceholderTextTest {
    @Test fun noticesAreRecognized() = listOf(
        "Reacted 👍 to: \"see you at 6\"", "Reacted ❤️ to your message", "Asha reacted 😂 to your message", "Liked a message",
        "Liked “see you at 6”", "Missed voice call", "📞 Missed group video call", "This message was deleted", "\u200eMissed call",
    ).forEach { assertTrue(it, PlaceholderText.isNotice(it, "Asha Rai")) }

    @Test fun mediaIsRecognized() = listOf(
        "📷 Photo", "📷 3 photos", "🎤 Voice message (0:12)", "🎥 Video (1:02)", "Sticker", "💟 Sticker", "📍 Live location",
        "📄 Invoice March.pdf (2 pages)", "👤 Ben", "Asha sent a photo.", "Asha Rai sent you a voice message", "Sent a reel by someone",
    ).forEach { assertTrue(it, PlaceholderText.isMedia(it, "Asha Rai")) }

    @Test fun realMessagesAreLeftAlone() = listOf(
        "Photo", "Video", "👍", "ok", "📷 look at this!", "Sent you a file, can you check it?", "I really liked your message",
        "He reacted badly to your message", "Loved the movie", "Missed call from mum, can you ring her?", "📍 meet here?", "❤️",
        "Did you get the voice message?",
    ).forEach { assertFalse(it, PlaceholderText.isNotice(it, "Asha") || PlaceholderText.isMedia(it, "Asha")) }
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
