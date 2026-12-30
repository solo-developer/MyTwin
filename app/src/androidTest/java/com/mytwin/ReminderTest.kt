package com.mytwin

import android.app.Notification
import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mytwin.ai.AiException
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.data.AwayNote
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import com.mytwin.data.PromiseWithName
import com.mytwin.data.ReminderChoice
import com.mytwin.debug.FakeReplyReceiver
import com.mytwin.history.ImportedChat
import com.mytwin.history.ImportedLine
import com.mytwin.screen.ScreenChat
import com.mytwin.screen.ScreenMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZonedDateTime

/** Reminders: only when certain, once, and never a message to anyone. */
@RunWith(AndroidJUnit4::class)
class ReminderTest {
    @get:Rule val app = TestApp()
    private val db get() = app.graph.db
    private val pipeline get() = app.graph.pipeline
    private val prefs get() = app.graph.prefs
    private val manager get() = app.context.getSystemService(NotificationManager::class.java)

    private fun shown(tag: String): Notification? = manager.activeNotifications.firstOrNull { it.tag == tag }?.notification
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.body() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    private fun Notification.tap(label: String) = actions.first { it.title.startsWith(label) }.actionIntent.send()

    private fun drafted(text: String = "Dinner?"): Draft {
        runBlocking {
            val lines = (1..6).flatMap { listOf(ImportedLine("Asha", "question $it", it * 1000L), ImportedLine("Me", "answer $it", it * 1000L + 500)) }
            app.graph.setContactEnabled(app.graph.repo.importChat(ImportedChat(Channel.WHATSAPP, "Asha", listOf("Asha", "Me"), lines), "Me"), true)
        }
        app.post(Channel.WHATSAPP, "Asha", text)
        assertTrue(app.waitFor { shown("draft") != null })
        return runBlocking { db.drafts().watchOpen().first() }.single().draft
    }
    /** Noon tomorrow: every reminder is due then, and it is not night. */
    private val noon = ZonedDateTime.now().plusDays(1).withHour(12).toInstant().toEpochMilli()
    private fun ring() = runBlocking { pipeline.remindDue(noon) }
    private fun next(): Long? = runBlocking { db.reminders().watchNext().first() }
    private val waiting = "Asha is still waiting for a reply"
    private fun assertQuiet() {
        ring()
        Thread.sleep(300)
        assertTrue("${shown("draft")?.title()}", shown("draft")?.title() != waiting)
        assertNull("not asked again", next())
        assertTrue(FakeReplyReceiver.replies.isEmpty())
    }
    private fun closeChat() {
        manager.activeNotifications.filter { it.tag.startsWith("WHATSAPP") }.forEach { manager.cancel(it.tag, it.id) }
        assertTrue(app.waitFor { CaptureStore.chats.value.none { CaptureStore.isWaiting(it.key) } })
        runBlocking { db.contacts().watchIdentities().first().single().let { db.contacts().update(it.copy(twoSidedAt = 0)) } }
    }

    @Test fun remindsOnceAndTheButtonsStillWork() {
        val d = drafted()
        assertTrue(next()!! >= d.incomingAt + 3 * 3_600_000L)
        runBlocking { pipeline.remindDue(d.incomingAt + 1000) }
        assertEquals("too early", "Reply to Asha (WhatsApp)", shown("draft")!!.title())
        ring()
        assertTrue(app.waitFor { shown("draft")?.title() == waiting })
        assertNull(next())
        assertTrue(FakeReplyReceiver.replies.isEmpty())
        shown("draft")!!.tap("Send")
        assertTrue(app.waitFor { FakeReplyReceiver.replies.size == 1 })
        ring()
        assertNull(shown("draft"))
    }

    @Test fun atNightItWaitsForTheMorning() {
        val d = drafted()
        val night = ZonedDateTime.now().plusDays(1).withHour(23)
        runBlocking { pipeline.remindDue(night.toInstant().toEpochMilli()) }
        assertEquals("Reply to Asha (WhatsApp)", shown("draft")!!.title())
        assertEquals(night.plusDays(1).withHour(8).withMinute(0).withSecond(0).withNano(0).toInstant().toEpochMilli(), next())
        assertEquals(DraftStatus.READY, runBlocking { db.drafts().get(d.id)!! }.status)
    }

    @Test fun quietAfterDismissing() { val d = drafted(); runBlocking { pipeline.dismiss(d.id) }; assertNull(next()); assertQuiet() }
    @Test fun quietWhenTheUserMayHaveAnswered() { drafted(); closeChat(); assertQuiet() }
    @Test fun quietWhenAnsweredInTheChatApp() {
        drafted()
        pipeline.onScreen(ScreenChat(Channel.WHATSAPP, "Asha", false, listOf(
            ScreenMessage("answer 6", true), ScreenMessage("Dinner?", false), ScreenMessage("yes at 7", true),
        )))
        assertTrue(app.waitFor { shown("draft") == null })
        assertQuiet()
    }
    @Test fun quietWhileAway() {
        drafted()
        prefs.saveAway(AwayNote(0, "College", "In college"))
        prefs.turnOnAway(prefs.awayNotes.value.single().id, System.currentTimeMillis() + 3_600_000)
        assertQuiet()
    }
    @Test fun quietWhenSwitchedOff() {
        drafted()
        prefs.setReminders(ReminderChoice(unanswered = false))
        assertQuiet()
        app.post(Channel.WHATSAPP, "Asha", "Hello?")
        assertTrue(app.waitFor { app.ai.draftRequests.size == 2 })
        Thread.sleep(300)
        assertNull(next())
    }
    @Test fun quietForAPlatformThatIsOff() { drafted(); prefs.setChannel(Channel.WHATSAPP, false); assertQuiet() }
    @Test fun aSeenButUnansweredChatIsStillCertain() {
        val d = drafted()
        closeChat()
        runBlocking { db.contacts().seenBothSides(d.identityId, System.currentTimeMillis() + 1000) }
        ring()
        assertTrue(app.waitFor { shown("draft")?.title() == waiting })
    }

    private fun promises(): List<PromiseWithName> = runBlocking { db.reminders().watchPromises().first() }
    private fun promised(): PromiseWithName {
        prefs.setReminders(ReminderChoice(promises = true))
        app.ai.promise = "Send the photos"
        val d = drafted("Can you send the photos?")
        assertTrue("a draft is not a promise yet", app.ai.promiseRequests.isEmpty())
        runBlocking { pipeline.send(d.id, "Sure, tonight at 8") }
        assertTrue(app.waitFor { promises().isNotEmpty() })
        return promises().single()
    }

    @Test fun findsPromisesInWhatWasReallySent() {
        assertEquals("Send the photos" to "Asha", promised().let { it.reminder.text to it.contactName })
        val prompt = app.ai.promiseRequests.single().user
        assertTrue(prompt, prompt.contains("Sure, tonight at 8") && prompt.contains("Can you send the photos?"))
        ring()
        assertTrue(app.waitFor { shown("promise") != null })
        assertEquals("You promised Asha" to "Send the photos", shown("promise")!!.let { it.title() to it.body() })
        assertNotNull("listed until it is done", promises().single().reminder.shownAt)

        shown("promise")!!.tap("Tomorrow")
        assertTrue(app.waitFor { shown("promise") == null && promises().single().reminder.shownAt == null })
        assertTrue(next()!! > System.currentTimeMillis() + 20 * 3_600_000L)
        runBlocking { pipeline.remindDue(noon + 48 * 3_600_000L) }
        assertTrue(app.waitFor { shown("promise") != null })
        shown("promise")!!.tap("Done")
        assertTrue(app.waitFor { shown("promise") == null && promises().isEmpty() })
        assertEquals("only the reply itself was sent", 1, FakeReplyReceiver.replies.size)
    }

    @Test fun promisesKeepTheirNumberOnThePhone() {
        prefs.setReminders(ReminderChoice(promises = true))
        app.ai.promise = "Call [number 1]"
        val d = drafted("Can you call 9841234567?")
        runBlocking { pipeline.send(d.id, "Sure, will call 9841234567 at 8") }
        assertTrue(app.waitFor { promises().isNotEmpty() })
        assertEquals("Call 9841234567", promises().single().reminder.text)
        assertFalse(app.ai.requests.any { it.user.contains("984123") })
    }

    @Test fun deletingAPersonDeletesTheirPromises() {
        promised()
        ring()
        assertTrue(app.waitFor { shown("promise") != null })
        runBlocking { app.graph.deleteContact(db.contacts().watchContacts().first().single().id) }
        assertTrue(app.waitFor { shown("promise") == null })
        assertTrue(promises().isEmpty())
    }

    @Test fun asksNothingUnlessSwitchedOn() {
        val d = drafted()
        app.ai.promise = "Send the photos"
        runBlocking { pipeline.send(d.id, "Will send tonight") }
        Thread.sleep(600)
        assertTrue(app.ai.promiseRequests.isEmpty() && promises().isEmpty())
    }

    @Test fun noPromiseAndAiErrorsLeaveNothing() {
        prefs.setReminders(ReminderChoice(promises = true))
        val d = drafted()
        runBlocking { pipeline.send(d.id, "ok") }
        assertTrue(app.waitFor { app.ai.promiseRequests.size == 1 })
        app.post(Channel.WHATSAPP, "Asha", "And dessert?")
        assertTrue(app.waitFor { shown("draft") != null })
        app.ai.failure = AiException(AiException.Kind.OFFLINE, "Couldn't reach it.")
        assertTrue(runBlocking { pipeline.send(db.drafts().watchOpen().first().single().draft.id, "will bring it") })
        assertTrue(app.waitFor { app.ai.promiseRequests.size == 2 })
        Thread.sleep(300)
        assertTrue(promises().isEmpty())
    }
}
