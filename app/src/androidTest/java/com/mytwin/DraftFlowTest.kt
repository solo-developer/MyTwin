package com.mytwin

import android.app.Notification
import android.app.NotificationManager
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mytwin.ai.AiException
import com.mytwin.ai.ProviderId
import com.mytwin.ai.Tone
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.data.Contact
import com.mytwin.data.DraftStatus
import com.mytwin.data.DraftWithName
import com.mytwin.data.GeneralProfile
import com.mytwin.debug.FakeReplyReceiver
import com.mytwin.history.ImportedChat
import com.mytwin.history.ImportedLine
import com.mytwin.screen.ScreenChat
import com.mytwin.screen.ScreenMessage
import com.mytwin.ui.EditReplyActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Message to draft to sent reply, with a stand-in AI. */
@RunWith(AndroidJUnit4::class)
class DraftFlowTest {
    @get:Rule val app = TestApp()
    private val db get() = app.graph.db

    private fun contacts(): List<Contact> = runBlocking { db.contacts().watchContacts().first() }
    private fun contact(name: String) = contacts().first { it.name == name }
    private fun open(): List<DraftWithName> = runBlocking { db.drafts().watchOpen().first() }
    private fun texts(name: String) = runBlocking { db.messages().newestForContact(contact(name).id, 100).asReversed().map { (if (it.message.fromMe) ">" else "<") + it.message.text } }

    /** Imports a chat with enough of the user's own messages for a personal profile. */
    private fun known(name: String, channel: Channel = Channel.WHATSAPP, on: Boolean = true) = runBlocking {
        val lines = (1..6).flatMap { listOf(ImportedLine(name, "question $it", it * 1000L), ImportedLine("Me", "answer $it", it * 1000L + 500)) }
        app.graph.repo.importChat(ImportedChat(channel, name, listOf(name, "Me"), lines), "Me").also { if (on) app.graph.setContactEnabled(it, true) }
    }
    private fun awaitDraft(incoming: String): DraftWithName {
        assertTrue("no draft for $incoming", app.waitFor { open().any { it.draft.incoming.last() == incoming } })
        return open().first { it.draft.incoming.last() == incoming }
    }

    @Test fun switchedOffContactsReachNeitherStorageNorAi() {
        app.post(Channel.WHATSAPP, "Asha", "private words")
        assertTrue(app.waitFor { contacts().any { it.name == "Asha" } })
        Thread.sleep(1000)
        assertFalse(contact("Asha").enabled)
        assertTrue(texts("Asha").isEmpty())
        assertEquals(0, app.ai.requests.size)

        // Switching on picks up the message that is still waiting.
        runBlocking { app.graph.setContactEnabled(contact("Asha").id, true) }
        assertTrue(awaitDraft("private words").draft.lowConfidence)
    }

    @Test fun switchingSomeoneOnOrOffKeepsTheirPlaceInTheList() {
        val ids = runBlocking { listOf("Asha" to 3L, "Ben" to 2L, "Chitra" to 1L).map { (name, at) -> db.contacts().insert(Contact(name = name, lastSeenAt = at)) } }
        listOf(ids[2] to true, ids[0] to true, ids[0] to false).forEach { (id, on) ->
            runBlocking { app.graph.setContactEnabled(id, on) }
            assertEquals(on, contacts().first { it.id == id }.enabled)
            assertEquals(ids, contacts().map { it.id })
        }
    }

    @Test fun draftsWithHistoryThenSendsExactlyOnce() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        val d = awaitDraft("Dinner?")
        assertEquals("Yes, 6pm!", d.draft.text)
        assertFalse(d.draft.lowConfidence)
        val prompt = app.ai.draftRequests.single().user
        assertTrue(prompt.contains("answer 6") && prompt.contains("Short and casual."))
        assertEquals("nothing may be sent before a tap", 0, FakeReplyReceiver.replies.size)

        runBlocking { List(5) { async(kotlinx.coroutines.Dispatchers.IO) { app.graph.pipeline.send(d.draft.id, "yep 6!") } }.awaitAll() }
        assertTrue(app.waitFor { FakeReplyReceiver.replies.isNotEmpty() })
        Thread.sleep(300)
        assertEquals(listOf<Pair<String?, String?>>("Asha" to "yep 6!"), FakeReplyReceiver.replies.toList())
        assertTrue(open().isEmpty())
        assertEquals(">yep 6!", texts("Asha").last())

        // The user's edit is shown to the AI next time.
        app.post(Channel.WHATSAPP, "Asha", "And dessert?")
        awaitDraft("And dessert?")
        assertTrue(app.ai.draftRequests.last().user.contains(""""owner_sent":"yep 6!""""))
    }

    @Test fun contactDetailsStayOnThePhone() {
        known("Asha")
        app.ai.draft = "Will call [number 1] and write to [email 1]"
        val text = "Call Ben on +977 984-1234567 or ben@example.com"
        app.post(Channel.WHATSAPP, "Asha", text)
        val d = awaitDraft(text)
        assertEquals("Will call +977 984-1234567 and write to ben@example.com", d.draft.text)
        assertFalse("nothing to fill in", d.draft.needsInput)
        assertTrue(app.ai.draftRequests.single().user.contains("Call Ben on [number 1] or [email 1]"))

        // Someone who isn't saved in the phone's contacts has a number for a name.
        app.post(Channel.WHATSAPP, "+977 980-7654321", "Hello")
        assertTrue(app.waitFor { contacts().any { it.name == "+977 980-7654321" } })
        runBlocking { app.graph.setContactEnabled(contact("+977 980-7654321").id, true) }
        awaitDraft("Hello")
        app.ai.requests.forEach { r -> listOf("1234567", "7654321", "@example").forEach { assertFalse(r.user, r.user.contains(it)) } }
    }

    @Test fun quickMessagesMakeOneDraft() {
        known("Asha")
        listOf("hey", "you there?", "dinner?").forEach { app.post(Channel.WHATSAPP, "Asha", it); Thread.sleep(60) }
        awaitDraft("dinner?")
        Thread.sleep(600)
        assertEquals(1, app.ai.draftRequests.size)
        assertEquals(1, open().size)
        assertTrue(app.ai.draftRequests.single().user.contains("you there?"))
    }

    @Test fun providerErrorIsShownAndCanBeRetried() {
        known("Asha")
        app.ai.failure = AiException(AiException.Kind.OFFLINE, "Couldn't reach it.")
        app.post(Channel.WHATSAPP, "Asha", "Hello?")
        val d = awaitDraft("Hello?")
        assertEquals(DraftStatus.FAILED, d.draft.status)
        assertEquals("Couldn't reach it.", d.draft.error)

        app.ai.failure = null
        runBlocking { app.graph.pipeline.retry(d.draft.id) }
        assertEquals(DraftStatus.READY, open().single().draft.status)

        // A failed "shorter" keeps the draft we already had.
        app.ai.failure = AiException(AiException.Kind.OFFLINE, "Couldn't reach it.")
        runBlocking { app.graph.pipeline.rewrite(d.draft.id, d.draft.text, "shorter") }
        assertEquals("Yes, 6pm!", open().single().draft.text)
        assertEquals(DraftStatus.READY, open().single().draft.status)
    }

    @Test fun noSendButtonWhileDraftHasGaps() {
        known("Asha")
        app.ai.draft = "Sure, at [time]"
        app.ai.missing = """["what time suits you"]"""
        app.post(Channel.WHATSAPP, "Asha", "When?")
        awaitDraft("When?")
        val manager = app.context.getSystemService(NotificationManager::class.java)
        assertTrue(app.waitFor { manager.activeNotifications.any { it.tag == "draft" } })
        val actions = manager.activeNotifications.first { it.tag == "draft" }.notification.actions.map { it.title.toString() }
        assertEquals(listOf("Fill in and send", "Dismiss"), actions)
    }

    private fun shown(): Notification? = app.context.getSystemService(NotificationManager::class.java)
        .activeNotifications.firstOrNull { it.tag == "draft" }?.notification
    private fun awaitShown(check: (Notification) -> Boolean = { true }): Notification {
        assertTrue("expected notification not shown", app.waitFor { shown()?.let(check) == true })
        return shown()!!
    }
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.body() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    private fun node(what: String, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        fun AccessibilityNodeInfo.search(): AccessibilityNodeInfo? =
            if (match(this)) this else (0 until childCount).firstNotNullOfOrNull { getChild(it)?.search() }
        var found: AccessibilityNodeInfo? = null
        assertTrue("$what not on screen", app.waitFor { found = app.inst.uiAutomation.rootInActiveWindow?.search(); found != null })
        return found!!
    }
    private fun field() = node("text box") { it.isEditable }
    private fun button(label: String) = node(label) { n -> n.isClickable && (n.text?.toString() == label || (0 until n.childCount).any { n.getChild(it)?.text?.toString() == label }) }
    private fun type(text: String) {
        field().performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
        assertTrue(app.waitFor { field().text?.toString() == text })
    }
    private fun tapEdit(n: Notification) = app.context.startActivity(
        EditReplyActivity.intent(app.context, open().single().draft.id).also { assertTrue(n.actions.any { a -> a.actionIntent.isActivity }) },
    )

    @Test fun draftPopsUpAndCanBeEditedOverAnotherApp() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        awaitDraft("Dinner?")
        val n = awaitShown()
        val channel = app.context.getSystemService(NotificationManager::class.java).getNotificationChannel(n.channelId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(listOf("Send", "Send in ~5 sec", "Edit"), n.actions.map { it.title.toString() })

        tapEdit(n)
        assertEquals("the draft must be filled in", "Yes, 6pm!", field().text.toString())
        button("Can't, sorry").performAction(AccessibilityNodeInfo.ACTION_CLICK)
        assertTrue(app.waitFor { field().text.toString() == "Can't, sorry" })
        assertEquals("choosing one must not send it", 0, FakeReplyReceiver.replies.size)
        type("Yes, 7pm!")
        button("Send").performAction(AccessibilityNodeInfo.ACTION_CLICK)
        assertTrue(app.waitFor { FakeReplyReceiver.replies.toList() == listOf<Pair<String?, String?>>("Asha" to "Yes, 7pm!") })
        assertTrue(app.waitFor { open().isEmpty() && shown() == null })
        assertEquals(">Yes, 7pm!", texts("Asha").last())
    }

    @Test fun gapsCannotBeSentFromTheEditBox() {
        known("Asha")
        app.ai.draft = "Sure, at [time]"
        app.ai.missing = """["what time suits you"]"""
        app.post(Channel.WHATSAPP, "Asha", "When?")
        awaitDraft("When?")
        tapEdit(awaitShown())
        assertEquals("Sure, at [time]", field().text.toString())
        assertFalse(button("Send").isEnabled)
        type("Sure, at 5")
        assertTrue(app.waitFor { button("Send").isEnabled })
        button("Send").performAction(AccessibilityNodeInfo.ACTION_CLICK)
        assertTrue(app.waitFor { FakeReplyReceiver.replies.toList() == listOf<Pair<String?, String?>>("Asha" to "Sure, at 5") })
    }

    @Test fun unsendableReplyOffersCopyAndOpenAndKeepsTheDraft() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        awaitDraft("Dinner?")
        val n = awaitShown()
        CaptureStore.clear() // As after a restart: the chat app's reply action is gone.
        n.actions.first().actionIntent.send()
        val failed = awaitShown { it.title() == "Not sent to Asha" }
        assertTrue(failed.body().contains("WhatsApp"))
        assertEquals(0, FakeReplyReceiver.replies.size)
        assertEquals(DraftStatus.READY, open().single().draft.status)
    }

    @Test fun notificationNeverShowsAnOlderTextThanItSends() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        val d = awaitDraft("Dinner?")
        awaitShown()
        app.ai.draft = "6!"
        runBlocking { app.graph.pipeline.rewrite(d.draft.id, d.draft.text, "shorter") }
        awaitShown { it.body() == "6!" }.actions.first().actionIntent.send()
        assertTrue(app.waitFor { FakeReplyReceiver.replies.toList() == listOf<Pair<String?, String?>>("Asha" to "6!") })
    }

    /** Starts a rewrite, runs [during] while the AI is still working, and returns what the rewrite gave. */
    private fun rewriteWhile(d: DraftWithName, during: () -> Unit): String? = runBlocking {
        val hold = CompletableDeferred<Unit>()
        val before = app.ai.requests.size
        app.ai.hold = hold
        val rewrite = async(Dispatchers.IO) { app.graph.pipeline.rewrite(d.draft.id, d.draft.text, "shorter") }
        assertTrue(app.waitFor { app.ai.requests.size > before })
        app.ai.hold = null
        during()
        hold.complete(Unit)
        rewrite.await()
    }

    @Test fun aSentDraftStaysSentWhenARewriteFinishesLate() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        val d = awaitDraft("Dinner?")
        awaitShown()
        assertNull(rewriteWhile(d) { runBlocking { assertTrue(app.graph.pipeline.send(d.draft.id, "yep")) } })
        val after = runBlocking { db.drafts().get(d.draft.id)!! }
        assertEquals(DraftStatus.SENT, after.status)
        assertEquals("yep", after.finalText)
        assertNull("no notification may offer to send it again", shown())
        runBlocking { app.graph.pipeline.dismiss(d.draft.id) }
        assertEquals(DraftStatus.SENT, runBlocking { db.drafts().get(d.draft.id)!! }.status)
    }

    @Test fun aReplacedDraftIsNotRevivedByALateRewrite() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        val d = awaitDraft("Dinner?")
        assertNull(rewriteWhile(d) { app.post(Channel.WHATSAPP, "Asha", "Or lunch?"); awaitDraft("Or lunch?") })
        assertEquals("Or lunch?", open().single().draft.incoming.last())
    }

    @Test fun requestInTheEditBoxRewritesWhatIsInIt() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        awaitDraft("Dinner?")
        tapEdit(awaitShown())
        type("Yes, 7pm!")
        app.ai.draft = "yep but after 6"
        val request = node("request box") { it.isEditable && it.text?.toString() != "Yes, 7pm!" }
        request.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "yes, but after 6")
        })
        assertTrue(app.waitFor { button("Rewrite").isEnabled })
        button("Rewrite").performAction(AccessibilityNodeInfo.ACTION_CLICK)
        assertTrue(app.waitFor { field().text?.toString() == "yep but after 6" })
        val prompt = app.ai.draftRequests.last().user
        assertTrue(prompt, prompt.contains("Previous draft: \"Yes, 7pm!\"") && prompt.contains("Request: \"yes, but after 6\""))
        assertEquals("rewriting must not send", 0, FakeReplyReceiver.replies.size)
        assertEquals("yep but after 6", open().single().draft.text)
    }

    @Test fun aToneTakesOneTapAndCanBeUndone() {
        known("Asha")
        app.ai.draft = "Sure, at [time]"
        app.ai.missing = """["what time suits you"]"""
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        awaitDraft("Dinner?")
        tapEdit(awaitShown())
        assertEquals("Sure, at [time]", field().text.toString())

        app.ai.draft = "oh sure, my calendar is SO full"
        app.ai.missing = "[]"
        button("Sarcastic").performAction(AccessibilityNodeInfo.ACTION_CLICK)
        assertTrue(app.waitFor { field().text?.toString() == app.ai.draft })
        assertTrue(app.ai.draftRequests.last().user.contains("Request: \"Make it sarcastic"))
        assertTrue(app.waitFor { button("Send").isEnabled })
        awaitShown { it.body() == app.ai.draft }

        button("Undo").performAction(AccessibilityNodeInfo.ACTION_CLICK)
        assertTrue(app.waitFor { field().text?.toString() == "Sure, at [time]" })
        assertTrue("the gap must be guarded again", app.waitFor { !button("Send").isEnabled })
        assertEquals("undo needs no AI", 2, app.ai.draftRequests.size)
        val n = awaitShown { it.body() == "Sure, at [time]" }
        assertEquals(listOf("Fill in and send", "Dismiss"), n.actions.map { it.title.toString() })
        assertEquals(0, FakeReplyReceiver.replies.size)
    }

    @Test fun undoDoesNotReopenASentDraft() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        val d = awaitDraft("Dinner?")
        runBlocking {
            assertTrue(app.graph.pipeline.send(d.draft.id, "yep"))
            assertFalse(app.graph.pipeline.restore(d.draft))
        }
        assertTrue(open().isEmpty())
    }

    @Test fun mediaAloneGetsNoDraftAndDoesNotRepeatOne() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "📷 Photo")
        assertTrue(app.waitFor { texts("Asha").last() == "<📷 Photo" })
        Thread.sleep(800)
        assertEquals(0, app.ai.requests.size)
        app.post(Channel.WHATSAPP, "Asha", "Nice?")
        awaitDraft("Nice?")
        assertTrue(app.ai.draftRequests.single().user.contains("📷 Photo"))
    }

    @Test fun notesReachOnlyTheRightDraftsAndSurviveLinking() {
        val asha = known("Asha")
        val ben = known("Ben", Channel.MESSENGER)
        runBlocking { db.contacts().setNotes(asha, "my sister"); db.contacts().setNotes(ben, "from work") }
        app.graph.prefs.setAboutMe("I work until 6")
        app.post(Channel.WHATSAPP, "Asha", "Dinner?")
        awaitDraft("Dinner?")
        val prompt = app.ai.draftRequests.last().user
        assertTrue(prompt.contains("my sister") && prompt.contains("I work until 6"))
        assertFalse(prompt.contains("from work"))
        runBlocking { app.graph.repo.link(asha, ben) }
        assertEquals("my sister\nfrom work", contact("Asha").notes)
    }

    @Test fun aPersonsToneReachesOnlyTheirDraftsAndSurvivesLinking() {
        val asha = known("Asha")
        val ben = known("Ben", Channel.MESSENGER)
        runBlocking { db.contacts().setTone(ben, Tone.SARCASTIC) }
        app.post(Channel.MESSENGER, "Ben", "Dinner?")
        val d = awaitDraft("Dinner?")
        assertTrue(app.ai.draftRequests.last().user.contains(Tone.SARCASTIC.always))
        runBlocking { app.graph.pipeline.rewrite(d.draft.id, d.draft.text, "yes, but after 6") }
        assertEquals(2, app.ai.draftRequests.size)
        assertTrue("a rewrite keeps the tone", app.ai.draftRequests.last().user.contains(Tone.SARCASTIC.always))
        app.post(Channel.WHATSAPP, "Asha", "Lunch?")
        awaitDraft("Lunch?")
        assertFalse(app.ai.draftRequests.last().user.contains(Tone.SARCASTIC.always))

        runBlocking { app.graph.repo.link(asha, ben) }
        assertEquals("taken over, as Asha had none", Tone.SARCASTIC, contact("Asha").tone)
        val cara = known("Cara", Channel.INSTAGRAM)
        runBlocking { db.contacts().setTone(cara, Tone.FORMAL); app.graph.repo.link(asha, cara) }
        assertEquals("her own stays", Tone.SARCASTIC, contact("Asha").tone)
        runBlocking { db.contacts().setTone(asha, null) }
        assertNull(contact("Asha").tone)
    }

    @Test fun generalProfileFollowsNewMessagesButNotOverTheUsersOwn() = runBlocking {
        val profiler = app.graph.profiler
        val prefs = app.graph.prefs
        val stranger = Contact(name = "Stranger", enabled = true).let { it.copy(id = db.contacts().insert(it)) }
        repeat(4) { known("Early $it") }
        assertEquals("Short and casual.", profiler.styleFor(stranger, app.ai).profile)
        assertEquals(24, prefs.generalProfile.value.messageCount)
        profiler.styleFor(stranger, app.ai)
        assertEquals("not rebuilt without enough new messages", 1, app.ai.requests.size)
        repeat(5) { known("Later $it") }
        profiler.styleFor(stranger, app.ai)
        assertEquals(2, app.ai.requests.size)
        assertEquals(54, prefs.generalProfile.value.messageCount)

        prefs.setGeneralProfile(GeneralProfile("Mine.", edited = true, messageCount = 0))
        assertEquals("Mine.", profiler.styleFor(stranger, app.ai).profile)
        assertEquals(2, app.ai.requests.size)
    }

    @Test fun replyTypedInTheChatAppIsLearnedAndClosesTheDraft() {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Are you coming on Friday?")
        awaitDraft("Are you coming on Friday?")
        app.graph.pipeline.onScreen(ScreenChat(Channel.WHATSAPP, "Asha", false, listOf(
            ScreenMessage("answer 6", true), ScreenMessage("Are you coming on Friday?", false), ScreenMessage("yes at 7", true),
        )))
        assertTrue(app.waitFor { open().isEmpty() })
        assertEquals(listOf(">answer 6", "<Are you coming on Friday?", ">yes at 7"), texts("Asha").takeLast(3))
    }

    @Test fun screenReadingIgnoresGroupsStrangersAndSwitchedOff() = runBlocking {
        known("Off", on = false)
        val before = texts("Off")
        val lines = listOf(ScreenMessage("secret", false))
        assertNull(app.graph.repo.ingestScreen(ScreenChat(Channel.WHATSAPP, "Off", false, lines)))
        assertNull(app.graph.repo.ingestScreen(ScreenChat(Channel.WHATSAPP, "Stranger", false, lines)))
        known("Asha")
        assertNull(app.graph.repo.ingestScreen(ScreenChat(Channel.WHATSAPP, "Asha", true, lines)))
        assertEquals(before, texts("Off"))
        assertEquals(2, contacts().size)
    }

    @Test fun importingAgainAddsOnlyWhatIsNew() = runBlocking {
        val id = known("Asha")
        app.graph.repo.ingestScreen(ScreenChat(Channel.WHATSAPP, "Asha", false, listOf(
            ScreenMessage("question 6", false), ScreenMessage("answer 6", true), ScreenMessage("in both", false), ScreenMessage("only on screen", true),
        )))
        val again = ImportedChat(Channel.WHATSAPP, "Asha", listOf("Asha", "Me"), listOf(
            ImportedLine("Asha", "question 6", 6000), ImportedLine("Me", "answer 6", 6500), ImportedLine("Asha", "in both", 7000),
        ))
        assertEquals(id, app.graph.repo.importChat(again, "Me"))
        val all = texts("Asha")
        assertEquals(listOf("<question 6", ">answer 6", "<in both", ">only on screen"), all.takeLast(4))
        assertEquals(14, all.size)
    }

    @Test fun linkingJoinsHistoryAndSeparatingSplitsIt() = runBlocking {
        val wa = known("Asha")
        val fb = known("Asha Rai", Channel.MESSENGER)
        app.graph.repo.link(wa, fb)
        assertEquals(listOf("Asha"), contacts().map { it.name })
        assertEquals(24, texts("Asha").size)

        app.graph.repo.unlink(db.contacts().identitiesOf(wa).first { it.channel == Channel.MESSENGER }.id)
        assertEquals(12, texts("Asha").size)
        assertFalse(contact("Asha Rai").enabled)
    }

    @Test fun deletingRemovesEverything() = runBlocking {
        known("Asha")
        app.post(Channel.WHATSAPP, "Asha", "Bye?")
        awaitDraft("Bye?")
        app.graph.providers.save(ProviderId.CLAUDE, "sk", "m", "")
        app.graph.prefs.setAboutMe("private")
        app.graph.deleteEverything()
        assertTrue(contacts().isEmpty() && open().isEmpty())
        assertNull(app.graph.prefs.aboutMe.value)
        db.query("SELECT (SELECT COUNT(*) FROM StoredMessage) + (SELECT COUNT(*) FROM Draft)", null).use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        assertFalse(app.graph.providers.state.value.configs.getValue(ProviderId.CLAUDE).hasKey)
    }
}

@RunWith(AndroidJUnit4::class)
class ProviderChoiceTest {
    @get:Rule val app = TestApp(fakeAi = false)
    private val p get() = app.graph.providers

    @Test fun onlyOneProviderIsEverActive() {
        assertNull(p.state.value.active)
        assertThrows(IllegalStateException::class.java) { p.activate(ProviderId.CLAUDE) }
        p.save(ProviderId.CLAUDE, "a", "", "")
        p.save(ProviderId.OPENAI, "b", "some-model", "")
        assertNull("saving must not activate", p.state.value.active)
        p.activate(ProviderId.CLAUDE)
        p.activate(ProviderId.OPENAI)
        assertEquals(ProviderId.OPENAI, p.state.value.active)

        // Losing the active one leaves none, instead of falling back to Claude.
        p.removeKey(ProviderId.OPENAI)
        assertNull(p.state.value.active)
        assertEquals(AiException.Kind.NOT_SET_UP, assertThrows(AiException::class.java) { p.active() }.kind)
    }
}
