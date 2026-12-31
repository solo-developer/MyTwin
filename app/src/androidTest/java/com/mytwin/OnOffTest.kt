package com.mytwin

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.data.AppPrefs
import com.mytwin.data.AwayMode
import com.mytwin.data.AwayNote
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import com.mytwin.data.Reminder
import com.mytwin.data.ReminderChoice
import com.mytwin.debug.FakeReplyReceiver
import com.mytwin.history.ImportedChat
import com.mytwin.history.ImportedLine
import com.mytwin.screen.ScreenChat
import com.mytwin.screen.ScreenMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZonedDateTime

/** MyTwin itself switched off: it keeps learning, but drafts nothing, asks the AI nothing and sends nothing by itself. */
@RunWith(AndroidJUnit4::class)
class OnOffTest {
    @get:Rule val app = TestApp()
    private val db get() = app.graph.db
    private val prefs get() = app.graph.prefs
    private val pipeline get() = app.graph.pipeline
    private val manager get() = app.context.getSystemService(NotificationManager::class.java)
    private val sent get() = FakeReplyReceiver.replies.map { it.second }

    private fun open(): List<Draft> = runBlocking { db.drafts().watchOpen().first() }.map { it.draft }
    private fun get(id: Long): Draft = runBlocking { db.drafts().get(id)!! }
    private fun shown(tag: String): Notification? = manager.activeNotifications.firstOrNull { it.tag == tag }?.notification
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.tap(label: String) = actions.first { it.title.startsWith(label) }.actionIntent.send()
    /** Long enough for a draft or an automatic reply that should not come. */
    private fun settle() = Thread.sleep(1_200)

    private fun turn(on: Boolean) = runBlocking { app.graph.setActive(on).join() }
    private fun asha(): Long = runBlocking {
        val lines = (1..6).flatMap { listOf(ImportedLine("Asha", "question $it", it * 1000L), ImportedLine("Me", "answer $it", it * 1000L + 500)) }
        app.graph.repo.importChat(ImportedChat(Channel.WHATSAPP, "Asha", listOf("Asha", "Me"), lines), "Me").also { app.graph.setContactEnabled(it, true) }
    }
    private fun post(text: String) = app.post(Channel.WHATSAPP, "Asha", text)
    private fun stored(text: String) = runBlocking {
        db.messages().newestForContact(db.contacts().watchContacts().first().single().id, 50).any { it.message.text == text }
    }
    private fun drafted(text: String = "Dinner?"): Draft {
        asha()
        post(text)
        assertTrue(app.waitFor { open().size == 1 && shown("draft") != null })
        return open().single()
    }

    @Test fun offStoresTheMessageAndNothingElse() {
        asha(); turn(false)
        post("Dinner?")
        assertTrue("not stored", app.waitFor { stored("Dinner?") })
        settle()
        assertTrue(app.ai.requests.isEmpty() && open().isEmpty() && sent.isEmpty())
        assertNull(shown("draft"))
    }

    @Test fun onAgainDraftsWhatIsStillWaitingOnce() {
        asha(); turn(false)
        post("Dinner?")
        assertTrue(app.waitFor { stored("Dinner?") })
        turn(true)
        assertTrue(app.waitFor { open().singleOrNull()?.incoming?.last() == "Dinner?" })
        assertTrue(app.waitFor { shown("draft") != null })
        turn(false); turn(true)
        settle()
        assertEquals(1, app.ai.draftRequests.size)
    }

    @Test fun onAgainLeavesAnsweredAndClosedChatsAlone() {
        asha(); turn(false)
        post("Dinner?")
        assertTrue(app.waitFor { stored("Dinner?") })
        pipeline.onScreen(ScreenChat(Channel.WHATSAPP, "Asha", false, listOf(
            ScreenMessage("answer 6", true), ScreenMessage("Dinner?", false), ScreenMessage("yes at 7", true),
        )))
        assertTrue("replies are still learned from", app.waitFor { stored("yes at 7") })
        turn(true)
        settle()
        assertTrue("answered", open().isEmpty())

        turn(false)
        post("And lunch?")
        assertTrue(app.waitFor { stored("And lunch?") })
        manager.activeNotifications.filter { it.tag.startsWith("WHATSAPP") }.forEach { manager.cancel(it.tag, it.id) }
        assertTrue(app.waitFor { CaptureStore.chats.value.none { CaptureStore.isWaiting(it.key) } })
        turn(true)
        settle()
        assertTrue("its notification is gone", open().isEmpty())
    }

    @Test fun turnedOffWhileTheAiIsWorking() {
        asha()
        val hold = CompletableDeferred<Unit>()
        app.ai.hold = hold
        post("Dinner?")
        assertTrue(app.waitFor { app.ai.requests.isNotEmpty() })
        turn(false)
        app.ai.hold = null
        hold.complete(Unit)
        settle()
        assertTrue(open().isEmpty())
        assertNull(shown("draft"))
        turn(true)
        assertTrue("it is not lost", app.waitFor { open().singleOrNull()?.status == DraftStatus.READY })
        // Otherwise it can appear during the next test.
        assertTrue(app.waitFor { shown("draft") != null })
    }

    @Test fun timedRepliesGoBackToDrafts() {
        val d = drafted()
        val soon = { System.currentTimeMillis() + 60_000 }
        assertTrue(runBlocking { pipeline.schedule(d.id, "yep 6!", soon()) })
        turn(false)
        assertEquals(DraftStatus.READY, get(d.id).status)
        assertEquals("yep 6!", get(d.id).reply)
        assertTrue(get(d.id).error!!.contains("turned off"))
        assertTrue(app.waitFor { shown("draft")?.title() == "Not sent to Asha yet" })

        // An older notification can still offer it.
        assertFalse(runBlocking { pipeline.schedule(d.id, "yep 7!", soon()) })
        assertEquals(DraftStatus.READY to "yep 7!", get(d.id).let { it.status to it.reply })
        // An alarm that was already on its way.
        runBlocking {
            db.drafts().update(get(d.id).copy(status = DraftStatus.SCHEDULED, sendAt = System.currentTimeMillis()))
            pipeline.sendDue(d.id)
        }
        assertEquals(DraftStatus.READY, get(d.id).status)
        turn(true)
        settle()
        assertTrue("sent $sent", sent.isEmpty())
        assertEquals(DraftStatus.READY, get(d.id).status)
    }

    @Test fun aTapStillSendsAWaitingDraft() {
        drafted()
        turn(false)
        shown("draft")!!.tap("Send")
        assertTrue(app.waitFor { sent == listOf("Yes, 6pm!") })
    }

    @Test fun anAwayNoteEndsAndNothingIsSentByItself() {
        assumeTrue(Edition.canAutoSend)
        asha()
        prefs.saveAway(AwayNote(0, "College", "I'm in college", 960, AwayMode.SEND_TEXT, "In college until 4"))
        prefs.turnOnAway(prefs.awayNotes.value.single().id, System.currentTimeMillis() + 3_600_000)
        assertTrue(app.waitFor { shown("away") != null })
        turn(false)
        assertNull(prefs.away())
        assertTrue(app.waitFor { shown("away") == null })
        post("Dinner?")
        assertTrue(app.waitFor { stored("Dinner?") })
        settle()
        assertTrue("sent $sent", sent.isEmpty())
        turn(true)
        assertTrue(app.waitFor { open().size == 1 && shown("draft") != null })
        settle()
        assertTrue("sent $sent", sent.isEmpty())
    }

    @Test fun rewritingAndRetryingAskNothing() {
        val d = drafted()
        turn(false)
        val asked = app.ai.requests.size
        assertNull(runBlocking { pipeline.rewrite(d.id, d.text, "shorter") })
        assertTrue(get(d.id).error!!.contains("MyTwin is off"))
        assertEquals("the draft is kept", d.text, get(d.id).text)
        runBlocking { db.drafts().update(d.copy(text = "", status = DraftStatus.FAILED)); pipeline.retry(d.id) }
        assertEquals(DraftStatus.FAILED, get(d.id).status)
        assertEquals(asked, app.ai.requests.size)
    }

    @Test fun onlyPromisesAreStillReminded() {
        prefs.setReminders(ReminderChoice(promises = true))
        val d = drafted()
        val noon = ZonedDateTime.now().plusDays(1).withHour(12).toInstant().toEpochMilli()
        runBlocking { db.reminders().insert(Reminder(identityId = d.identityId, text = "Send the photos", dueAt = noon - 1000)) }
        turn(false)
        runBlocking { pipeline.remindDue(noon) }
        assertTrue(app.waitFor { shown("promise")?.title() == "You promised Asha" })
        assertEquals("Reply to Asha (WhatsApp)", shown("draft")!!.title())
        // A reply sent by hand is not checked for promises: that would ask the AI.
        val asked = app.ai.requests.size
        runBlocking { pipeline.send(d.id, "Will bring it tonight") }
        settle()
        assertEquals(asked, app.ai.requests.size)
    }

    @Test fun staysOffAfterARestartAndDeletingEverythingTurnsItOn() {
        turn(false)
        assertFalse(AppPrefs(app.context.getSharedPreferences("app.test", Context.MODE_PRIVATE)).active.value)
        prefs.clear()
        assertTrue(prefs.active.value)
    }
}
