package com.mytwin

import android.app.Notification
import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mytwin.ai.AiException
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.data.AwayMode
import com.mytwin.data.AwayNote
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import com.mytwin.debug.FakeReplyReceiver
import com.mytwin.draft.DraftPipeline
import com.mytwin.history.ImportedChat
import com.mytwin.history.ImportedLine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Away notes: drafts mention them, and only a note that says so sends by itself. */
@RunWith(AndroidJUnit4::class)
class AwayTest {
    @get:Rule val app = TestApp()
    private val db get() = app.graph.db
    private val prefs get() = app.graph.prefs
    private val manager get() = app.context.getSystemService(NotificationManager::class.java)
    private val sent get() = FakeReplyReceiver.replies.map { it.second }

    private fun open(): List<Draft> = runBlocking { db.drafts().watchOpen().first() }.map { it.draft }
    private fun shown(tag: String): Notification? = manager.activeNotifications.firstOrNull { it.tag == tag }?.notification
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.tap(label: String) = actions.first { it.title.startsWith(label) }.actionIntent.send()

    /** Knows Asha's chat, with [own] messages of the user in it. */
    private fun asha(own: Int = 6, on: Boolean = true): Long = runBlocking {
        val lines = (1..6).flatMap { listOfNotNull(ImportedLine("Asha", "question $it", it * 1000L), ImportedLine("Me", "answer $it", it * 1000L + 500).takeIf { _ -> it <= own }) }
        app.graph.repo.importChat(ImportedChat(Channel.WHATSAPP, "Asha", listOf("Asha", "Me"), lines), "Me").also { if (on) app.graph.setContactEnabled(it, true) }
    }
    private fun away(mode: AwayMode, forMs: Long = 3_600_000) {
        prefs.saveAway(AwayNote(prefs.awayNotes.value.firstOrNull()?.id ?: 0, "College", "I'm in college", 960, mode, OWN))
        prefs.turnOnAway(prefs.awayNotes.value.single().id, System.currentTimeMillis() + forMs)
    }
    private fun post(text: String) = app.post(Channel.WHATSAPP, "Asha", text)
    private fun awaitOpen(text: String): Draft {
        assertTrue("no draft for $text", app.waitFor { open().any { it.incoming.last() == text } })
        return open().first { it.incoming.last() == text }
    }
    private fun awaitSent(count: Int) = assertTrue("sent $sent", app.waitFor { sent.size >= count })
    /** Long enough for anything that is going to be sent. */
    private fun settle() = Thread.sleep(1_200)
    private fun automatic() = assumeTrue(Edition.canAutoSend)

    @Test fun draftOnlyMentionsItAndNeverSends() {
        asha(); away(AwayMode.DRAFT)
        post("Lunch?")
        val d = awaitOpen("Lunch?")
        assertTrue(app.ai.draftRequests.last().user.contains("I'm in college"))
        assertEquals(prefs.away()!!.since, d.awaySince)
        settle()
        assertTrue(sent.isEmpty())
        assertTrue(app.waitFor { shown("away")?.title()?.startsWith("College is on until") == true })
        shown("away")!!.tap("Turn off")
        assertTrue(app.waitFor { prefs.away() == null && shown("away") == null })
    }

    @Test fun playEditionNeverSendsByItself() {
        assumeFalse(Edition.canAutoSend)
        asha()
        listOf(AwayMode.SEND_TEXT, AwayMode.SEND_AI).forEach { away(it); post("Hi $it"); awaitOpen("Hi $it") }
        settle()
        assertTrue(sent.isEmpty())
    }

    @Test fun ownTextGoesOutOnceAndTheDraftStays() {
        automatic(); asha(); away(AwayMode.SEND_TEXT)
        post("Lunch?")
        awaitOpen("Lunch?")
        post("Or dinner?")
        val d = awaitOpen("Or dinner?")
        settle()
        assertEquals(listOf(OWN), sent)
        assertEquals("the first message is still unanswered", listOf("Lunch?", "Or dinner?"), d.incoming)
        assertEquals(1, open().size)
        // It says nothing about how the user writes, or that they have seen the chat.
        val contact = runBlocking { db.contacts().watchContacts().first() }.single()
        assertEquals(6, runBlocking { db.messages().ownCount(contact.id) })
        assertFalse(runBlocking { db.messages().writtenByHand(contact.id, 100) }.any { it.message.text == OWN })

        // The user's answer still works, and is a real answer.
        assertTrue(runBlocking { app.graph.pipeline.send(d.id, "Dinner!") })
        awaitSent(2)
        assertTrue(open().isEmpty())
        // The next stretch of being away tells them again.
        prefs.turnOffAway(); Thread.sleep(20); away(AwayMode.SEND_TEXT)
        post("You there?")
        awaitSent(3)
        assertEquals(listOf(OWN, "Dinner!", OWN), sent)
        assertEquals("answered messages don't come back", listOf("You there?"), awaitOpen("You there?").incoming)
    }

    @Test fun aiAnswersByItselfOnce() {
        automatic(); asha(); away(AwayMode.SEND_AI)
        prefs.setAboutMe("secret plan")
        runBlocking { db.contacts().setNotes(db.contacts().watchContacts().first().single().id, "secret gift") }
        post("Lunch?")
        awaitSent(1)
        settle()
        assertEquals(listOf("Yes, 6pm!"), sent)
        assertTrue(open().isEmpty())
        assertEquals("Sent to Asha for you", shown("draft")!!.title())
        val prompt = app.ai.draftRequests.single().user
        assertFalse("private notes need the user to check the reply", prompt.contains("secret"))
        assertTrue(prompt.contains("The owner will not read this draft"))
    }

    @Test fun aiStopsAtTheCap() {
        automatic(); asha(); away(AwayMode.SEND_AI)
        repeat(DraftPipeline.MAX_ANSWERS) { post("Message $it"); awaitSent(it + 1); Thread.sleep(100) }
        post("One more")
        awaitOpen("One more")
        settle()
        assertEquals(List(DraftPipeline.MAX_ANSWERS) { "Yes, 6pm!" } + OWN, sent)
    }

    private fun assertOwnTextInstead() {
        away(AwayMode.SEND_AI)
        post("Lunch?")
        awaitOpen("Lunch?")
        awaitSent(1)
        settle()
        assertEquals(listOf(OWN), sent)
        assertEquals(1, open().size)
        assertTrue(app.waitFor { shown("draft") != null })
    }
    @Test fun gapsAreNotSent() { automatic(); asha(); app.ai.draft = "At [time]"; app.ai.missing = """["time"]"""; assertOwnTextInstead() }
    @Test fun unlistedGapsAreNotSent() { automatic(); asha(); app.ai.draft = "At [time]"; assertOwnTextInstead() }
    @Test fun urgentMessagesWaitForTheUser() { automatic(); asha(); app.ai.urgency = "high"; assertOwnTextInstead() }
    @Test fun littleHistoryIsNotEnough() { automatic(); asha(own = 2); assertOwnTextInstead() }
    @Test fun failedDraftsStillTellPeople() {
        automatic(); asha()
        app.ai.failure = AiException(AiException.Kind.OFFLINE, "Couldn't reach it.")
        assertOwnTextInstead()
        assertEquals(DraftStatus.FAILED, open().single().status)
    }

    @Test fun anApprovedReplyIsNotReplacedByTheAi() {
        automatic(); asha()
        post("Lunch?")
        val d = awaitOpen("Lunch?")
        runBlocking { app.graph.pipeline.schedule(d.id, "yep, at 1", System.currentTimeMillis() + 60_000) }
        away(AwayMode.SEND_AI)
        post("Hello?")
        val next = awaitOpen("Hello?")
        settle()
        assertEquals(listOf(OWN), sent)
        assertTrue("yep, at 1" in next.alternatives)
    }

    @Test fun switchingOffStopsAReplyBeingWritten() {
        automatic(); asha(); away(AwayMode.SEND_AI)
        val hold = CompletableDeferred<Unit>()
        app.ai.hold = hold
        post("Lunch?")
        assertTrue(app.waitFor { app.ai.requests.isNotEmpty() })
        prefs.turnOffAway()
        hold.complete(Unit)
        awaitOpen("Lunch?")
        settle()
        assertTrue(sent.isEmpty())
    }

    @Test fun openingTheChatStopsIt() {
        automatic(); asha(); away(AwayMode.SEND_AI)
        val hold = CompletableDeferred<Unit>()
        app.ai.hold = hold
        post("Lunch?")
        assertTrue(app.waitFor { app.ai.requests.isNotEmpty() })
        CaptureStore.markOpened(CaptureStore.chats.value.single().key)
        hold.complete(Unit)
        awaitOpen("Lunch?")
        settle()
        assertTrue(sent.isEmpty())
    }

    @Test fun earlierMessagesAndOtherPeopleGetNothing() {
        automatic(); asha(on = false)
        // Asha is off, and Asha's message came before the note.
        post("Lunch?")
        assertTrue(app.waitFor { CaptureStore.chats.value.isNotEmpty() })
        away(AwayMode.SEND_TEXT)
        app.post(Channel.WHATSAPP, "Ben", "Hi")
        settle()
        assertEquals(0, app.ai.requests.size)
        val id = runBlocking { db.contacts().watchContacts().first() }.first { it.name == "Asha" }.id
        runBlocking { app.graph.setContactEnabled(id, true) }
        awaitOpen("Lunch?")
        settle()
        assertTrue(sent.isEmpty())
    }

    @Test fun outdatedDraftsAskOnce() {
        asha(); away(AwayMode.DRAFT)
        post("Lunch?")
        val d = awaitOpen("Lunch?")
        assertTrue(app.waitFor { shown("draft") != null })
        prefs.turnOffAway()
        assertTrue(app.graph.pipeline.awayEnded(d))
        shown("draft")!!.tap("Send")
        assertTrue(app.waitFor { shown("draft")?.title() == "Not sent to Asha yet" })
        assertTrue(sent.isEmpty())
        shown("draft")!!.tap("Send")
        awaitSent(1)
        assertEquals(listOf("Yes, 6pm!"), sent)
    }

    @Test fun timedRepliesDueAfterTheEndAskFirst() {
        asha(); away(AwayMode.DRAFT)
        post("Lunch?")
        val d = awaitOpen("Lunch?")
        runBlocking {
            app.graph.pipeline.schedule(d.id, "In college!", System.currentTimeMillis() + 60_000)
            prefs.turnOffAway()
            db.drafts().update(db.drafts().get(d.id)!!.copy(sendAt = System.currentTimeMillis()))
            app.graph.pipeline.sendDue(d.id)
        }
        assertTrue(sent.isEmpty())
        assertEquals(DraftStatus.READY, open().single().status)
        assertEquals("In college!", open().single().reply)
    }

    @Test fun endsByTheClock() {
        automatic(); asha(); away(AwayMode.SEND_TEXT, forMs = 100)
        Thread.sleep(150)
        post("Lunch?")
        assertEquals(null, awaitOpen("Lunch?").awaySince)
        settle()
        assertTrue(sent.isEmpty())
    }

    @Test fun editingANoteThatIsOnKeepsItsStart() {
        away(AwayMode.DRAFT)
        val before = prefs.away()!!
        prefs.saveAway(before.note.copy(text = "At work"))
        assertEquals(before.copy(note = before.note.copy(text = "At work")), prefs.away())
        prefs.deleteAway(before.note.id)
        assertEquals(null, prefs.away())
    }

    private companion object { const val OWN = "In college till 4" }
}
