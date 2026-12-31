package com.mytwin

import android.app.Notification
import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mytwin.ai.AiException
import com.mytwin.capture.CaptureStore
import com.mytwin.ai.Tone
import com.mytwin.capture.Channel
import com.mytwin.data.AwayMode
import com.mytwin.data.AwayNote
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import com.mytwin.debug.FakeReplyReceiver
import com.mytwin.draft.Answered
import com.mytwin.draft.DraftPipeline
import com.mytwin.draft.RecapPerson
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
        val asha = asha(); away(AwayMode.DRAFT)
        runBlocking { db.contacts().setTone(asha, Tone.SARCASTIC) }
        post("Lunch?")
        val d = awaitOpen("Lunch?")
        assertTrue(app.ai.draftRequests.last().user.contains("I'm in college"))
        assertTrue("the user reads this draft, so it has their tone", app.ai.draftRequests.last().user.contains(Tone.SARCASTIC.always))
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

    @Test fun teamsNeverGetsAnAutomaticReply() = neverAnswersByItself(Channel.TEAMS)

    @Test fun viberNeverGetsAnAutomaticReply() = neverAnswersByItself(Channel.VIBER)

    private fun neverAnswersByItself(channel: Channel) {
        automatic()
        prefs.setChannel(channel, true)
        prefs.setAboutMe("I work until 6")
        val lines = (1..6).flatMap { listOf(ImportedLine("Ben", "question $it", it * 1000L), ImportedLine("Me", "answer $it", it * 1000L + 500)) }
        runBlocking { app.graph.setContactEnabled(app.graph.repo.importChat(ImportedChat(channel, "Ben", listOf("Ben", "Me"), lines), "Me"), true) }
        listOf(AwayMode.SEND_TEXT, AwayMode.SEND_AI).forEach { away(it); app.post(channel, "Ben", "Hi $it"); awaitOpen("Hi $it") }
        settle()
        assertTrue("sent $sent", sent.isEmpty())
        val prompt = app.ai.draftRequests.last().user
        assertTrue("the user reads this draft, so it may use their notes", prompt.contains("I work until 6"))
        assertFalse(prompt.contains("The owner will not read this draft"))
    }

    @Test fun repliesWithContactDetailsWaitForTheUser() {
        automatic(); asha(); away(AwayMode.SEND_AI)
        app.ai.draft = "It's [number 1]"
        post("Is 9841234567 still Ben's number?")
        val d = awaitOpen("Is 9841234567 still Ben's number?")
        assertEquals("It's 9841234567", d.text)
        settle()
        assertEquals(listOf(OWN), sent)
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
        runBlocking { db.contacts().setTone(db.contacts().watchContacts().first().single().id, Tone.SARCASTIC) }
        post("Lunch?")
        awaitSent(1)
        settle()
        assertEquals(listOf("Yes, 6pm!"), sent)
        assertTrue(open().isEmpty())
        assertEquals("Sent to Asha for you", shown("draft")!!.title())
        val prompt = app.ai.draftRequests.single().user
        assertFalse("private notes need the user to check the reply", prompt.contains("secret"))
        assertFalse("nobody checks how the joke lands", prompt.contains(Tone.SARCASTIC.always))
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

    private fun recap(): List<RecapPerson> = runBlocking { prefs.endedAway.value?.let { app.graph.recap.load(it) }.orEmpty() }
    private fun knownToo(name: String) = runBlocking {
        val lines = (1..6).flatMap { listOf(ImportedLine(name, "question $it", it * 1000L), ImportedLine("Me", "answer $it", it * 1000L + 500)) }
        app.graph.setContactEnabled(app.graph.repo.importChat(ImportedChat(Channel.WHATSAPP, name, listOf(name, "Me"), lines), "Me"), true)
    }

    @Test fun endingByTheClockSaysWhoWrote() {
        asha(); knownToo("Ben")
        away(AwayMode.DRAFT, forMs = 4_000)
        post("Lunch?")
        app.post(Channel.WHATSAPP, "Ben", "📷 Photo")
        val d = awaitOpen("Lunch?")
        assertEquals("not before it is over", null, shown("away_recap"))
        // The alarm may be minutes late, so do what it does.
        assertTrue(app.waitFor { prefs.away() == null })
        runBlocking { app.graph.endAwayIfOver() }
        assertTrue(app.waitFor { shown("away_recap") != null })
        assertEquals("While you were away: 2 people wrote", shown("away_recap")!!.title())
        assertTrue(shown("away_recap")!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString().endsWith("still need an answer."))
        assertEquals(setOf("Asha" to "Lunch?", "Ben" to "📷 Photo"), recap().map { it.name to it.lastText }.toSet())
        assertEquals(d.id, recap().first { it.name == "Asha" }.draftId)

        // Once only, and what the user answers moves down.
        manager.cancel("away_recap", 0)
        runBlocking { app.graph.endAwayIfOver(); app.graph.pipeline.send(d.id, "yes") }
        settle()
        assertEquals(null, shown("away_recap"))
        assertEquals(listOf("Ben" to Answered.NO, "Asha" to Answered.YES), recap().map { it.name to it.answered })
        prefs.closeEndedAway()
        assertTrue(recap().isEmpty())
    }

    @Test fun theRecapShowsWhatWasSentAndWhoStillWaits() {
        automatic(); asha(); away(AwayMode.SEND_TEXT)
        post("Lunch?")
        awaitOpen("Lunch?")
        awaitSent(1)
        // What a chat app does once we replied through its notification.
        manager.activeNotifications.filter { it.tag.startsWith("WHATSAPP") }.forEach { manager.cancel(it.tag, it.id) }
        settle()
        assertTrue(app.waitFor { shown("away") != null })
        shown("away")!!.tap("Turn off")
        assertTrue(app.waitFor { shown("away_recap") != null })
        val p = recap().single()
        assertEquals("the automatic text is not an answer", Answered.NO, p.answered)
        assertEquals(listOf(OWN), p.sentForYou)
    }

    @Test fun theRecapDoesNotClaimWhatItCannotKnow() {
        asha(); away(AwayMode.DRAFT)
        post("Lunch?")
        awaitOpen("Lunch?")
        runBlocking { db.contacts().watchIdentities().first().single().let { db.contacts().update(it.copy(twoSidedAt = 0)) } }
        manager.activeNotifications.filter { it.tag.startsWith("WHATSAPP") }.forEach { manager.cancel(it.tag, it.id) }
        assertTrue(app.waitFor { CaptureStore.openedAt(CaptureStore.chats.value.single().key) != null })
        prefs.turnOffAway()
        assertEquals(Answered.UNSURE, recap().single().answered)
    }

    @Test fun oneAbsenceAcrossTwoNotesAndNoneWhenNobodyWrote() {
        asha(); away(AwayMode.DRAFT)
        prefs.deleteAway(prefs.away()!!.note.id)
        assertTrue(prefs.endedAway.value != null && recap().isEmpty())
        settle()
        assertEquals(null, shown("away_recap"))

        away(AwayMode.DRAFT)
        assertEquals("a new absence replaces the old list", null, prefs.endedAway.value)
        val began = prefs.away()!!.since
        post("Lunch?")
        awaitOpen("Lunch?")
        prefs.saveAway(AwayNote(0, "Work", "At work"))
        prefs.turnOnAway(prefs.awayNotes.value.last().id, System.currentTimeMillis() + 3_600_000)
        assertTrue(prefs.away()!!.since > began)
        prefs.turnOffAway()
        assertEquals("Work" to began, prefs.endedAway.value!!.let { it.name to it.from })
        assertEquals("Lunch?", recap().single().lastText)
    }

    private companion object { const val OWN = "In college till 4" }
}
