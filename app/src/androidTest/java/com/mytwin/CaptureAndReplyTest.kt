package com.mytwin

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.capture.ReplySender
import com.mytwin.debug.FakeReplyReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Notification in, reply out, through the real Android services. */
@RunWith(AndroidJUnit4::class)
class CaptureAndReplyTest {
    @get:Rule val app = TestApp()

    @Test fun capturesEachChannelAndReplies() {
        for (channel in Channel.entries) {
            val sender = "Asha ${channel.label}"
            app.post(channel, sender, "Are you free?")
            assertTrue("$channel not captured", app.waitFor { CaptureStore.chats.value.any { it.contactName == sender } })
            val chat = CaptureStore.chats.value.first { it.contactName == sender }
            assertEquals(channel, chat.channel)
            assertEquals("Are you free?", chat.messages.single().text)

            assertTrue(ReplySender.send(app.context, chat.key, "Yes, 6pm"))
            assertTrue("$channel reply lost", app.waitFor { FakeReplyReceiver.replies.lastOrNull() == sender to "Yes, 6pm" })
        }
        assertFalse(ReplySender.send(app.context, "unknown chat", "text"))
    }

    @Test fun skipsGroupsAndOneTimeCodes() {
        app.post(Channel.WHATSAPP, "Ben", "Lunch?", group = "Family")
        app.post(Channel.SMS, "Bank", "Your OTP is 482913")
        // Posted last: once it shows up, the two above have been handled.
        app.post(Channel.SMS, "Marker", "done")
        assertTrue(app.waitFor { CaptureStore.chats.value.any { it.contactName == "Marker" } })
        val names = CaptureStore.chats.value.map { it.contactName }
        assertTrue("captured $names", names.none { it in setOf("Ben", "Family", "Bank") })
    }

    @Test fun skipsPlatformsSwitchedOff() {
        app.graph.prefs.setChannel(Channel.INSTAGRAM, false)
        app.post(Channel.INSTAGRAM, "Asha", "hi")
        app.post(Channel.SMS, "Marker", "done")
        assertTrue(app.waitFor { CaptureStore.chats.value.any { it.contactName == "Marker" } })
        assertTrue(CaptureStore.chats.value.none { it.contactName == "Asha" })
    }
}
