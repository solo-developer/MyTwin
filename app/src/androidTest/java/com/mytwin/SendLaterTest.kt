package com.mytwin

import android.app.Notification
import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mytwin.ai.AiException
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import com.mytwin.data.DraftWithName
import com.mytwin.debug.FakeReplyReceiver
import com.mytwin.history.ImportedChat
import com.mytwin.history.ImportedLine
import com.mytwin.screen.ScreenChat
import com.mytwin.screen.ScreenMessage
import com.mytwin.ui.EditReplyActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Timed replies: only what the user approved, once, and only if nothing changed meanwhile. */
@RunWith(AndroidJUnit4::class)
class SendLaterTest {
    @get:Rule val app = TestApp()
    private val db get() = app.graph.db
    private val pipeline get() = app.graph.pipeline
    private val manager get() = app.context.getSystemService(NotificationManager::class.java)
    private val sent get() = FakeReplyReceiver.replies.toList()

    private fun open(): List<DraftWithName> = runBlocking { db.drafts().watchOpen().first() }
    private fun get(id: Long): Draft = runBlocking { db.drafts().get(id)!! }
    private fun shown(): Notification? = manager.activeNotifications.firstOrNull { it.tag == "draft" }?.notification
    private fun awaitShown(title: String): Notification {
        assertTrue("$title, but was ${shown()?.title()}", app.waitFor { shown()?.title()?.startsWith(title) == true })
        return shown()!!
    }
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.body() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    private fun Notification.tap(label: String) = actions.first { it.title.startsWith(label) }.actionIntent.send()

    private fun drafted(text: String = "Dinner?"): Draft {
        runBlocking {
            val lines = (1..6).flatMap { listOf(ImportedLine("Asha", "question $it", it * 1000L), ImportedLine("Me", "answer $it", it * 1000L + 500)) }
            app.graph.setContactEnabled(app.graph.repo.importChat(ImportedChat(Channel.WHATSAPP, "Asha", listOf("Asha", "Me"), lines), "Me"), true)
        }
        return message(text)
    }
    private fun message(text: String): Draft {
        app.post(Channel.WHATSAPP, "Asha", text)
        assertTrue(app.waitFor { open().any { it.draft.incoming.last() == text } })
        return open().first { it.draft.incoming.last() == text }.draft
    }
    private fun schedule(d: Draft, text: String = "yep 6!", inMs: Long = 60_000): Boolean =
        runBlocking { pipeline.schedule(d.id, text, System.currentTimeMillis() + inMs) }
    /** As if the time had come, without waiting for it. */
    private fun due(d: Draft, lateBy: Long = 0) = runBlocking {
        db.drafts().update(db.drafts().get(d.id)!!.copy(sendAt = System.currentTimeMillis() - lateBy))
        pipeline.sendDue(d.id)
    }
    private fun assertHeld(d: Draft, reason: String) {
        val n = awaitShown("Not sent to Asha yet")
        assertTrue(n.body(), n.body().contains(reason) && n.body().contains("yep 6!"))
        assertEquals(DraftStatus.READY, get(d.id).status)
        assertEquals("yep 6!", get(d.id).reply)
        assertTrue(sent.isEmpty())
    }

    @Test fun oneTapSendsLaterExactlyOnce() {
        val d = drafted()
        val tapped = System.currentTimeMillis()
        awaitShown("Reply to Asha").tap("Send in ~5 sec")
        assertEquals(listOf("Send now", "Edit", "Cancel"), awaitShown("Sending to Asha at").actions.map { it.title.toString() })
        assertTrue(sent.isEmpty())
        assertTrue(app.waitFor(20_000) { sent.isNotEmpty() })
        assertTrue("sent too early", System.currentTimeMillis() - tapped >= 4_500)
        runBlocking { pipeline.sendDue(d.id) }
        Thread.sleep(500)
        assertEquals(listOf<Pair<String?, String?>>("Asha" to "Yes, 6pm!"), sent)
        assertEquals(DraftStatus.SENT, get(d.id).status)
        assertNull(shown())
    }

    @Test fun sendsTheApprovedTextNotALaterRewrite() {
        val d = drafted()
        val hold = CompletableDeferred<Unit>()
        runBlocking {
            val before = app.ai.requests.size
            app.ai.hold = hold
            val rewrite = async(Dispatchers.IO) { pipeline.rewrite(d.id, d.text, "shorter") }
            assertTrue(app.waitFor { app.ai.requests.size > before })
            assertTrue(schedule(d))
            app.ai.hold = null
            hold.complete(Unit)
            assertNull(rewrite.await())
        }
        due(d)
        assertTrue(app.waitFor { sent == listOf<Pair<String?, String?>>("Asha" to "yep 6!") })
    }

    @Test fun aNewMessageHoldsItAndTheNextDraftKnowsIt() {
        val d = drafted()
        schedule(d)
        val hold = CompletableDeferred<Unit>()
        app.ai.hold = hold
        app.post(Channel.WHATSAPP, "Asha", "Or lunch?")
        assertHeld(d, "new message")
        app.ai.hold = null
        hold.complete(Unit)
        assertTrue(app.waitFor { open().singleOrNull()?.draft?.incoming?.last() == "Or lunch?" })
        assertTrue(app.ai.draftRequests.last().user.contains("yep 6!"))
        assertTrue("the approved reply must stay in reach", "yep 6!" in open().single().draft.alternatives)
    }

    @Test fun aHeldReplySurvivesAnAiFailure() {
        val d = drafted()
        schedule(d)
        app.ai.failure = AiException(AiException.Kind.OFFLINE, "Couldn't reach it.")
        app.post(Channel.WHATSAPP, "Asha", "Or lunch?")
        assertTrue(app.waitFor { get(d.id).error?.contains("Couldn't reach it.") == true })
        assertHeld(d, "no new draft")
        assertEquals(1, open().size)
    }

    @Test fun aReplayedNotificationDoesNotHoldIt() {
        val d = drafted()
        schedule(d)
        val chat = CaptureStore.chats.value.first { it.contactName == "Asha" }
        runBlocking { pipeline.onIncoming(chat).join() }
        assertEquals(DraftStatus.SCHEDULED, get(d.id).status)
    }

    @Test fun answeringInTheChatAppCancelsIt() {
        val d = drafted()
        schedule(d)
        pipeline.onScreen(ScreenChat(Channel.WHATSAPP, "Asha", false, listOf(
            ScreenMessage("answer 6", true), ScreenMessage("Dinner?", false), ScreenMessage("yes at 7", true),
        )))
        assertTrue(app.waitFor { get(d.id).status == DraftStatus.DISMISSED && shown() == null })
        due(d)
        assertTrue(sent.isEmpty())
    }

    @Test fun openingTheChatHoldsItUnlessTheAnswerIsVisible() {
        val d = drafted()
        schedule(d)
        runBlocking { db.contacts().identity(d.identityId)!!.let { db.contacts().update(it.copy(twoSidedAt = 0)) } }
        // What a chat app does when its chat is opened.
        manager.activeNotifications.filter { it.tag != "draft" }.forEach { manager.cancel(it.tag, it.id) }
        assertTrue(app.waitFor { CaptureStore.openedAt(d.chatKey) != null })
        due(d)
        assertHeld(d, "opened this chat")

        // The user looks and sends it later after all. This time MyTwin saw the chat, with no answer in it.
        schedule(d)
        CaptureStore.markOpened(d.chatKey)
        runBlocking { db.contacts().seenBothSides(d.identityId, System.currentTimeMillis()) }
        due(d)
        assertTrue(app.waitFor { sent.size == 1 })
    }

    @Test fun switchingOffCancelsIt() {
        val d = drafted()
        schedule(d)
        app.graph.prefs.setChannel(Channel.WHATSAPP, false)
        due(d)
        assertEquals(DraftStatus.DISMISSED, get(d.id).status)

        app.graph.prefs.setChannel(Channel.WHATSAPP, true)
        val next = message("Lunch?")
        schedule(next)
        runBlocking { app.graph.setContactEnabled(open().single().contactId, false) }
        due(next)
        assertEquals(DraftStatus.DISMISSED, get(next.id).status)
        assertTrue(sent.isEmpty())
    }

    @Test fun muchTooLateAsksInstead() {
        val d = drafted()
        schedule(d)
        due(d, lateBy = (if (app.graph.sendLater.isExact) 11 else 21) * 60_000L)
        assertHeld(d, "phone was off")
    }

    @Test fun anEarlyAlarmSendsNothing() {
        val d = drafted()
        schedule(d)
        runBlocking { pipeline.sendDue(d.id) }
        assertEquals(DraftStatus.SCHEDULED, get(d.id).status)
        assertTrue(sent.isEmpty())
    }

    @Test fun aLostReplyActionOffersToCopy() {
        val d = drafted()
        schedule(d)
        CaptureStore.clear()
        due(d)
        awaitShown("Not sent to Asha")
        assertEquals("yep 6!", get(d.id).reply)
        assertEquals(DraftStatus.READY, get(d.id).status)
        assertFalse("can't be scheduled again either", schedule(d))
    }

    @Test fun sendNowEditAndCancelStopTheTimer() {
        val d = drafted()
        schedule(d, inMs = 6_000)
        awaitShown("Sending to Asha at").tap("Cancel")
        assertEquals("yep 6!", awaitShown("Reply to Asha").body())
        schedule(d, inMs = 6_000)
        awaitShown("Sending to Asha at")
        app.context.startActivity(EditReplyActivity.intent(app.context, d.id))
        assertTrue(app.waitFor { get(d.id).status == DraftStatus.READY })
        Thread.sleep(7_000)
        assertTrue("sent although stopped", sent.isEmpty())

        schedule(d, inMs = 5_000)
        awaitShown("Sending to Asha at").tap("Send now")
        assertTrue(app.waitFor { sent.size == 1 })
        Thread.sleep(6_000)
        assertEquals(1, sent.size)
    }

    @Test fun gapsCannotBeScheduled() {
        app.ai.draft = "Sure, at [time]"
        app.ai.missing = """["what time suits you"]"""
        val d = drafted()
        assertFalse(schedule(d, "Sure, at [time]"))
        assertTrue(schedule(d, "Sure, at 5"))
        assertEquals("Send now", awaitShown("Sending to Asha at").actions.first().title.toString())
    }

    @Test fun swipingDismisses() {
        val d = drafted()
        awaitShown("Reply to Asha").deleteIntent.send()
        assertTrue(app.waitFor { get(d.id).status == DraftStatus.DISMISSED })
        schedule(message("Lunch?"))
        assertNull("a scheduled reply is not lost by a swipe", awaitShown("Sending to Asha at").deleteIntent)
    }

    @Test fun deletingStopsTheTimer() {
        val d = drafted()
        schedule(d, inMs = 5_000)
        runBlocking { app.graph.deleteContact(open().single().contactId) }
        Thread.sleep(6_500)
        assertTrue(sent.isEmpty() && shown() == null)
    }
}
