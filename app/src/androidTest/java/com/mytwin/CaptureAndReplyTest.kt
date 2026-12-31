package com.mytwin

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.capture.ReplySender
import com.mytwin.debug.FakeReplyReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Notification in, reply out, through the real Android services. */
@RunWith(AndroidJUnit4::class)
class CaptureAndReplyTest {
    @get:Rule val app = TestApp()

    @Test fun capturesEachChannelAndReplies() {
        for (channel in Edition.channels) {
            app.graph.prefs.setChannel(channel, true)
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
        app.post(Channel.MESSENGER, "Bank", "Your OTP is 482913")
        // Posted last: once it shows up, the two above have been handled.
        app.post(Channel.MESSENGER, "Marker", "done")
        assertTrue(app.waitFor { CaptureStore.chats.value.any { it.contactName == "Marker" } })
        val names = CaptureStore.chats.value.map { it.contactName }
        assertTrue("captured $names", names.none { it in setOf("Ben", "Family", "Bank") })
    }

    @Test fun skipsPlatformsSwitchedOff() {
        app.graph.prefs.setChannel(Channel.INSTAGRAM, false)
        app.post(Channel.INSTAGRAM, "Asha", "hi")
        app.post(Channel.MESSENGER, "Marker", "done")
        assertTrue(app.waitFor { CaptureStore.chats.value.any { it.contactName == "Marker" } })
        assertTrue(CaptureStore.chats.value.none { it.contactName == "Asha" })
    }

    @Test fun teamsAndViberAreOffUntilSwitchedOnAndViberIsNeverInThePlayEdition() {
        val careful = listOf(Channel.TEAMS, Channel.VIBER)
        careful.forEach {
            assertFalse(it in app.graph.prefs.channels.value)
            app.post(it, "Asha", "hi")
        }
        app.post(Channel.MESSENGER, "Marker", "done")
        assertTrue(app.waitFor { CaptureStore.chats.value.any { it.contactName == "Marker" } })
        assertTrue(CaptureStore.chats.value.none { it.contactName == "Asha" })
        careful.forEach { app.graph.prefs.setChannel(it, true) }
        assertTrue(Channel.TEAMS in app.graph.prefs.channels.value)
        assertEquals(Edition.readsOpenChats, Channel.VIBER in app.graph.prefs.channels.value)
    }

    @Test fun readsNothingWithoutConsentWhereItIsNeeded() {
        assumeTrue(Edition.needsConsent)
        // As after "Delete all data": Android still lets MyTwin read notifications.
        app.graph.prefs.clear()
        app.post(Channel.WHATSAPP, "Asha", "hi")
        Thread.sleep(1_000)
        assertTrue(CaptureStore.chats.value.isEmpty())
        app.graph.prefs.setPrivacyRead()
        app.post(Channel.WHATSAPP, "Marker", "done")
        assertTrue(app.waitFor { CaptureStore.chats.value.any { it.contactName == "Marker" } })
    }

    @Test fun onlyDeclaresWhatTheEditionMayUse() {
        val info = app.context.packageManager.getPackageInfo(
            app.context.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES,
        )
        val restricted = setOf("READ_SMS", "USE_EXACT_ALARM").map { "android.permission.$it" }
        val used = info.requestedPermissions.orEmpty().filter { it in restricted }
        val readsScreens = info.services.orEmpty().any { it.permission == "android.permission.BIND_ACCESSIBILITY_SERVICE" }
        assertEquals(if (Edition.readsOpenChats) restricted.toSet() else emptySet<String>(), used.toSet())
        assertEquals(Edition.readsOpenChats, readsScreens)
    }
}
