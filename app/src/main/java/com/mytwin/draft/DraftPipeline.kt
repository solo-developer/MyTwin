package com.mytwin.draft

import com.mytwin.ai.AiException
import com.mytwin.ai.AiProvider
import com.mytwin.ai.DraftContext
import com.mytwin.ai.EditExample
import com.mytwin.ai.PromptBuilder
import com.mytwin.ai.PromptLine
import com.mytwin.ai.WritingHabits
import com.mytwin.ai.draftReply
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.capture.IncomingChat
import com.mytwin.capture.MessageListenerService
import com.mytwin.capture.ReplySender
import com.mytwin.data.AppDatabase
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import com.mytwin.data.Identity
import com.mytwin.data.MessageRepo
import com.mytwin.screen.ScreenChat
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/** From an incoming message to a draft. Nothing here ever sends without a call to [send]. */
class DraftPipeline(
    private val context: Context,
    private val db: AppDatabase,
    private val repo: MessageRepo,
    private val profiler: StyleProfiler,
    private val notifier: DraftNotifier,
    private val scope: CoroutineScope,
    private val provider: () -> AiProvider,
    private val aboutMe: () -> String?,
    private val sendLater: SendLater,
    private val isOn: (Channel) -> Boolean,
    private val waitMs: Long = 5_000,
) {
    private val storing = Mutex()
    /** Held whenever a draft's status changes, so that a sent or closed draft can't be reopened. */
    private val changing = Mutex()
    private val pending = ConcurrentHashMap<Long, Job>()
    private val lastScreen = ConcurrentHashMap<Channel, ScreenChat>()

    fun onIncoming(chat: IncomingChat): Job = scope.launch {
        val identity = storing.withLock { repo.recordIncoming(chat) } ?: return@launch
        val newestAt = chat.messages.last().timestamp
        val isMediaOnly = chat.messages.takeLastWhile { !it.fromMe }.all { it.isMedia }
        changing.withLock {
            // At once, not after the AI has answered: the reply may be due in seconds.
            db.drafts().open(identity.id).filter { it.status == DraftStatus.SCHEDULED && newestAt > (it.newestAt ?: 0) }
                // Usually a new draft follows and makes the sound.
                .forEach { holdLocked(it, "A new message came in.", alert = isMediaOnly) }
        }
        val waiting = chat.messages.takeLastWhile { !it.fromMe }
        // A photo or voice note alone gets no draft: the AI can't see it.
        val incomingAt = waiting.lastOrNull { !it.isMedia }?.timestamp ?: return@launch
        // Reconnecting to Android replays old notifications.
        if (db.drafts().countFor(chat.key, incomingAt) > 0) return@launch
        val unanswered = waiting.map { it.text }

        val job = launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            // People often send several messages in a row.
            delay(waitMs)
            createDraft(identity.id, chat.key, chat.packageName, unanswered, incomingAt)
        }
        pending.put(identity.id, job)?.cancel()
        job.start()
    }

    fun onScreen(chat: ScreenChat) {
        // Android reports every tiny redraw.
        if (lastScreen.put(chat.channel, chat) == chat) return
        scope.launch {
            val identity = storing.withLock { repo.ingestScreen(chat) } ?: return@launch
            if (repo.isAnswered(identity.id)) {
                pending.remove(identity.id)?.cancel()
                closeOpen(identity.id)
            }
        }
    }

    /** Drafts for messages that were already waiting when the user switched this person on. */
    fun onContactEnabled(contactId: Long) {
        scope.launch {
            val identities = db.contacts().identitiesOf(contactId)
            identities.forEach { repo.syncSms(it) }
            CaptureStore.chats.value
                .filter { chat -> identities.any { it.channel == chat.channel && (it.externalKey == chat.key || it.displayName == chat.contactName) } }
                .forEach { onIncoming(it) }
        }
    }

    private suspend fun createDraft(identityId: Long, chatKey: String, packageName: String, incoming: List<String>, incomingAt: Long) {
        val base = Draft(
            identityId = identityId, chatKey = chatKey, packageName = packageName,
            incoming = incoming, incomingAt = incomingAt, createdAt = System.currentTimeMillis(),
        )
        val approved = db.drafts().open(identityId).firstNotNullOfOrNull { it.finalText }
        val draft = generate(base, unsent = approved) ?: return
        changing.withLock {
            // Again, because one may have been scheduled while the AI was working.
            val held = db.drafts().open(identityId).firstOrNull { it.finalText != null }
            if (draft.status == DraftStatus.FAILED && held != null) {
                val kept = held.copy(incoming = draft.incoming, incomingAt = draft.incomingAt)
                holdLocked(kept, "A new message came in, and there is no new draft: ${draft.error}", alert = true)
                return
            }
            closeOpenLocked(identityId)
            val offered = (listOfNotNull(held?.finalText) + draft.alternatives).filter { it != draft.text }.distinct()
            val id = db.drafts().insert(draft.copy(alternatives = offered))
            notifyFor(draft.copy(id = id, alternatives = offered))
        }
    }

    /**
     * Returns null when no draft is wanted any more. Provider errors become a FAILED draft.
     * With a [request], rewrites [previous] the way the user asked.
     */
    private suspend fun generate(draft: Draft, request: String? = null, previous: String = draft.reply, unsent: String? = null): Draft? {
        var identity = db.contacts().identity(draft.identityId) ?: return null
        repo.syncSms(identity)
        identity = db.contacts().identity(draft.identityId) ?: return null
        val contact = db.contacts().contact(identity.contactId)?.takeIf { it.enabled } ?: return null
        if (request == null && repo.isAnswered(identity.id)) return null

        return try {
            val ai = provider()
            val style = profiler.styleFor(contact, ai)
            val history = db.messages().newestForContact(contact.id, 500)
            val own = history.filter { it.message.fromMe }.map { it.message.text }
            val habits = WritingHabits.of(if (own.size >= StyleProfiler.MIN_OWN) own else db.messages().ownTexts(200))
            fun natural(text: String) = if (habits?.usesLongDashes == true) text else WritingHabits.withoutLongDashes(text)
            val reply = ai.draftReply(
                PromptBuilder.DRAFT_SYSTEM,
                PromptBuilder.draftUser(
                    DraftContext(
                        contactName = contact.name,
                        channel = identity.channel.label,
                        styleProfile = style.profile,
                        profileIsGeneral = style.isGeneral,
                        examples = StyleProfiler.pickExamples(history, draft.incoming),
                        edits = db.drafts().edited(contact.id, 5).map { EditExample(it.text, it.finalText!!) },
                        recent = history.take(RECENT).asReversed().map {
                            PromptLine(it.message.text, it.message.fromMe, it.message.timestamp, it.channel.label)
                        },
                        incoming = draft.incoming,
                        now = System.currentTimeMillis(),
                        zone = ZoneId.systemDefault(),
                        contactNotes = contact.notes,
                        ownerNotes = aboutMe(),
                        habits = habits,
                        unsentReply = unsent,
                        request = request,
                        previousDraft = previous.takeIf { request != null },
                    ),
                ),
            )
            draft.copy(
                intent = reply.intent, urgency = reply.urgency, text = natural(reply.draft), finalText = null, sendAt = null,
                alternatives = reply.alternatives.map(::natural).filter { it.isNotBlank() }.take(2),
                missingInfo = reply.missingInfo,
                lowConfidence = db.messages().ownCount(contact.id) < StyleProfiler.MIN_OWN,
                contextStale = isStale(identity), status = DraftStatus.READY, error = null,
            )
        } catch (e: AiException) {
            // Keep a good draft when only the change to it failed.
            draft.copy(status = if (draft.text.isEmpty()) DraftStatus.FAILED else draft.status, error = e.message)
        }
    }

    private fun isStale(identity: Identity): Boolean = identity.smsThreadId == null &&
        (identity.twoSidedAt ?: 0) < System.currentTimeMillis() - STALE_MS

    /** Tries a failed draft again. */
    suspend fun retry(draftId: Long) {
        val draft = db.drafts().get(draftId) ?: return
        val updated = generate(draft)
        if (updated == null) dismiss(draftId) else saveIfOpen(updated, alwaysNotify = true)
    }

    /**
     * Rewrites [current], the text the user is looking at, the way they ask, e.g. "yes, but after 6".
     * Returns the new text, or null if there is none: the AI failed, or the draft was closed meanwhile.
     */
    suspend fun rewrite(draftId: Long, current: String, request: String): String? {
        val draft = db.drafts().get(draftId) ?: return null
        val updated = generate(draft, request, current)
        if (updated == null) {
            dismiss(draftId)
            return null
        }
        return updated.text.takeIf { saveIfOpen(updated, alwaysNotify = false) && updated.error == null }
    }

    /** Undoes a rewrite. [draft] is as it was before, so its gaps are guarded again too. */
    suspend fun restore(draft: Draft): Boolean = saveIfOpen(draft.copy(error = null), alwaysNotify = false)

    /** The AI takes seconds, in which the draft may have been sent, dismissed or replaced by a newer one. */
    private suspend fun saveIfOpen(updated: Draft, alwaysNotify: Boolean): Boolean = changing.withLock {
        val status = db.drafts().get(updated.id)?.status
        if (status != DraftStatus.READY && status != DraftStatus.FAILED) return false
        db.drafts().update(updated)
        // Its Send button sends the newest text, so it must never keep showing an older one.
        if (alwaysNotify || notifier.isShowing(updated.id)) notifyFor(updated)
        return true
    }

    /**
     * Sends [text] through the chat app. Call only from a user tap. Returns false if the chat app
     * no longer accepts a reply from here; nothing was sent then, and the draft stays open.
     */
    suspend fun send(draftId: Long, text: String): Boolean = changing.withLock {
        val draft = db.drafts().get(draftId) ?: return false
        // A double tap must not send twice.
        if (draft.status == DraftStatus.SENT) return true
        if (!ReplySender.send(context, draft.chatKey, text)) return false
        markSentLocked(draft, text)
        return true
    }

    private suspend fun markSentLocked(draft: Draft, text: String) {
        db.drafts().update(draft.copy(status = DraftStatus.SENT, finalText = text, error = null))
        repo.recordSent(draft.identityId, text)
        sendLater.cancel(draft.id)
        notifier.cancel(draft.id)
    }

    /** Send was tapped on the notification. If that fails, the notification offers to copy the reply. */
    suspend fun sendFromNotification(draftId: Long) {
        val draft = db.drafts().get(draftId) ?: return
        if (draft.needsInput || send(draftId, draft.reply)) return
        couldNotSend(draft)
    }

    private suspend fun couldNotSend(draft: Draft) {
        val identity = db.contacts().identity(draft.identityId) ?: return
        val contact = db.contacts().contact(identity.contactId) ?: return
        notifier.showCouldNotSend(draft, contact.name, identity.channel)
    }

    /**
     * Sends exactly [text] at [at]. Call only from a user tap. Returns false if that is already
     * impossible, in which case a notification offers to copy the reply.
     */
    suspend fun schedule(draftId: Long, text: String, at: Long): Boolean = changing.withLock {
        val draft = db.drafts().get(draftId) ?: return false
        if (draft.status == DraftStatus.SCHEDULED) return true
        if (draft.status != DraftStatus.READY || text.isBlank() || draft.hasGap(text)) return false
        val approved = draft.copy(finalText = text, error = null)
        if (CaptureStore.replyAction(draft.chatKey) == null) {
            couldNotSend(approved)
            return false
        }
        // What happened in the chat before this tap doesn't count against the reply.
        CaptureStore.forgetOpened(draft.chatKey)
        val scheduled = approved.copy(
            status = DraftStatus.SCHEDULED, sendAt = at, newestAt = CaptureStore.newestAt(draft.chatKey) ?: draft.incomingAt,
        )
        db.drafts().update(scheduled)
        sendLater.set(draftId, at)
        notifyFor(scheduled)
        return true
    }

    /** "Send in ..." was tapped on the notification. */
    suspend fun scheduleFromNotification(draftId: Long, wait: Long) {
        val draft = db.drafts().get(draftId) ?: return
        if (!draft.needsInput) schedule(draftId, draft.reply, System.currentTimeMillis() + wait)
    }

    /** Back to a normal draft, with the approved text kept. */
    suspend fun unschedule(draftId: Long) = changing.withLock {
        val draft = db.drafts().get(draftId)?.takeIf { it.status == DraftStatus.SCHEDULED } ?: return@withLock
        val ready = draft.copy(status = DraftStatus.READY, sendAt = null)
        sendLater.cancel(draftId)
        db.drafts().update(ready)
        notifyFor(ready)
    }

    /** Stops a timed reply and says why. The draft stays open. */
    private suspend fun holdLocked(draft: Draft, why: String, alert: Boolean) {
        val held = draft.copy(status = DraftStatus.READY, sendAt = null, error = "Not sent yet. $why")
        sendLater.cancel(draft.id)
        db.drafts().update(held)
        // Updating a notification is silent, a new one is not.
        if (alert) notifier.cancel(draft.id)
        notifyFor(held, why)
    }

    /** The time of a scheduled reply has come. Sends it only if nothing has changed since the user approved it. */
    suspend fun sendDue(draftId: Long) {
        if (db.drafts().get(draftId)?.status != DraftStatus.SCHEDULED) return
        if (!CaptureStore.listenerConnected.value) {
            // The alarm started the app. Android brings back the chat's notification, and with it the way to reply.
            MessageListenerService.reconnect(context)
            withTimeoutOrNull(LISTENER_WAIT_MS) { CaptureStore.listenerConnected.first { it } }
        }
        changing.withLock {
            val draft = db.drafts().get(draftId)?.takeIf { it.status == DraftStatus.SCHEDULED } ?: return
            val text = draft.finalText ?: return
            val dueAt = draft.sendAt ?: return
            val now = System.currentTimeMillis()
            if (now < dueAt - 500) return sendLater.set(draftId, dueAt)

            val before = db.contacts().identity(draft.identityId) ?: return
            repo.syncSms(before)
            val identity = db.contacts().identity(draft.identityId) ?: return
            val isWanted = db.contacts().contact(identity.contactId)?.enabled == true && isOn(identity.channel)
            if (!isWanted || repo.isAnswered(identity.id)) return dismissLocked(draftId)

            val openedAt = CaptureStore.openedAt(draft.chatKey)
            val canSeeAnswer = identity.smsThreadId != null || (identity.twoSidedAt ?: 0) >= (openedAt ?: 0) - SCREEN_SLACK_MS
            val why = when {
                (CaptureStore.newestAt(draft.chatKey) ?: 0) > (draft.newestAt ?: 0) -> "A new message came in."
                now - dueAt > LATE_MS + (if (sendLater.isExact) 0 else SendLater.WINDOW_MS) -> "It was due at ${notifier.time(dueAt)}, but the phone was off or asleep."
                openedAt != null && !canSeeAnswer -> "You opened this chat, so you may have answered already."
                else -> null
            }
            if (why != null) return holdLocked(draft, why, alert = true)

            // Before sending, so that a crash in between can never send it twice.
            val ready = draft.copy(status = DraftStatus.READY, sendAt = null)
            db.drafts().update(ready)
            if (ReplySender.send(context, draft.chatKey, text)) markSentLocked(ready, text) else couldNotSend(ready)
        }
    }

    /** Android forgets alarms on a restart, an update or a forced stop. Overdue ones ring at once. */
    suspend fun setAlarmsAgain() = db.drafts().scheduled().forEach { sendLater.set(it.id, it.sendAt ?: 0) }

    /** How long the user usually takes to answer this person. */
    suspend fun usualGap(contactId: Long): Long? = ReplyTiming.usualGap(db.messages().newestForContact(contactId, 500))

    suspend fun dismiss(draftId: Long) = changing.withLock { dismissLocked(draftId) }

    private suspend fun dismissLocked(draftId: Long) {
        db.drafts().dismiss(listOf(draftId))
        forget(draftId)
    }

    /** Takes away a draft's notification and alarm. */
    fun forget(draftId: Long) {
        sendLater.cancel(draftId)
        notifier.cancel(draftId)
    }

    private suspend fun closeOpen(identityId: Long) = changing.withLock { closeOpenLocked(identityId) }

    private suspend fun closeOpenLocked(identityId: Long) {
        val open = db.drafts().open(identityId).map { it.id }
        db.drafts().dismiss(open)
        open.forEach(::forget)
    }

    private suspend fun notifyFor(draft: Draft, heldBecause: String? = null) {
        val identity = db.contacts().identity(draft.identityId) ?: return
        val contact = db.contacts().contact(identity.contactId) ?: return
        val wait = ReplyTiming.suggest(usualGap(contact.id), draft.reply, System.currentTimeMillis() - draft.incomingAt)
        notifier.show(draft, contact.name, identity.channel, wait, heldBecause)
    }

    suspend fun forgetEverything() {
        db.drafts().scheduled().forEach { sendLater.cancel(it.id) }
        pending.values.forEach { it.cancel() }
        pending.clear()
        lastScreen.clear()
        notifier.cancelAll()
    }

    private companion object {
        const val RECENT = 20
        const val LISTENER_WAIT_MS = 5_000L
        const val LATE_MS = 10 * 60 * 1000L
        /** Reading the chat and losing its notification happen at about the same time, in either order. */
        const val SCREEN_SLACK_MS = 5_000L
        const val STALE_MS = 3 * 24 * 60 * 60 * 1000L
    }
}
