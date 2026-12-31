package com.mytwin.draft

import com.mytwin.ai.AiException
import com.mytwin.ai.AiProvider
import com.mytwin.ai.AwayContext
import com.mytwin.ai.ContactMask
import com.mytwin.ai.DraftContext
import com.mytwin.ai.EditExample
import com.mytwin.ai.PromptLine
import com.mytwin.ai.WritingHabits
import com.mytwin.ai.draftReply
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.capture.IncomingChat
import com.mytwin.capture.MessageListenerService
import com.mytwin.capture.ReplySender
import com.mytwin.data.AppDatabase
import com.mytwin.data.AutoReply
import com.mytwin.data.Away
import com.mytwin.data.AwayMode
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import com.mytwin.data.Identity
import com.mytwin.data.MessageRepo
import com.mytwin.data.Reminder
import com.mytwin.screen.ScreenChat
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * From an incoming message to a draft. Nothing is sent without a tap, with one exception: while an
 * away note is on that the user set to send by itself. Only [autoSendLocked] does that, and never on
 * a work platform.
 */
class DraftPipeline(
    private val context: Context,
    private val db: AppDatabase,
    private val repo: MessageRepo,
    private val profiler: StyleProfiler,
    private val notifier: DraftNotifier,
    private val scope: CoroutineScope,
    private val provider: () -> AiProvider,
    private val aboutMe: () -> String?,
    /** The away note that is on right now, if any. */
    private val away: () -> Away?,
    private val sendLater: SendLater,
    private val reminders: Reminders,
    private val isOn: (Channel) -> Boolean,
    private val remindsOfDrafts: () -> Boolean,
    /** Whether MyTwin is on. While off, messages are stored and nothing more. */
    private val isActive: () -> Boolean,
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
        if (!isActive()) return@launch
        val waiting = chat.messages.takeLastWhile { !it.fromMe }
        // A photo or voice note alone gets no draft: the AI can't see it.
        val incomingAt = waiting.lastOrNull { !it.isMedia }?.timestamp ?: return@launch
        // Reconnecting to Android replays old notifications.
        if (db.drafts().countFor(chat.key, incomingAt) > 0) return@launch
        val unanswered = waiting.map { it.text }

        val job = launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            // People often send several messages in a row.
            delay(waitMs)
            createDraft(identity, chat, unanswered, incomingAt)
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

    /** Drafts for messages that are still waiting. Those that have a draft already, or an answer, get none. */
    fun onTurnedOn() = CaptureStore.chats.value.filter { CaptureStore.isWaiting(it.key) }.forEach { onIncoming(it) }

    /** Gives up drafts being written, and turns timed replies back into normal drafts. */
    suspend fun onTurnedOff() {
        // It may be on again by now.
        if (isActive()) return
        pending.values.forEach { it.cancel() }
        pending.clear()
        changing.withLock {
            if (!isActive()) db.drafts().scheduled().forEach { holdLocked(it, TURNED_OFF, alert = false) }
        }
    }

    private suspend fun createDraft(identity: Identity, chat: IncomingChat, incoming: List<String>, incomingAt: Long) {
        if (!isActive()) return
        // Messages from before the note was switched on were not written to someone who is away.
        val now = away()?.takeIf { !identity.channel.needsCare && incomingAt >= it.since && it.note.activeMode != AwayMode.DRAFT }
        val approved = db.drafts().open(identity.id).firstNotNullOfOrNull { it.finalText }
        /** Set when the AI's reply may go out by itself. */
        val unseen = now?.takeIf { it.note.activeMode == AwayMode.SEND_AI && approved == null && mayAnswerAlone(identity, it) }
        // At once: nobody should wait for an AI that may be slow or fail.
        if (now != null && unseen == null) changing.withLock { withContext(NonCancellable) { autoSendLocked(identity.id, chat.key, now) } }

        repo.syncSms(identity)
        val base = Draft(
            identityId = identity.id, chatKey = chat.key, packageName = chat.packageName,
            incoming = repo.withUnanswered(identity.id, incoming), incomingAt = incomingAt, createdAt = System.currentTimeMillis(),
        )
        val draft = generate(base, unsent = approved, unseen = unseen != null) ?: return
        // From here a newer message must not stop this halfway.
        changing.withLock { withContext(NonCancellable) { saveNewLocked(draft, chat, unseen) } }
    }

    private suspend fun saveNewLocked(draft: Draft, chat: IncomingChat, unseen: Away?) {
        // Turned off while the AI was working.
        if (!isActive()) return
        val identityId = draft.identityId
        // Again, because one may have been scheduled while the AI was working.
        val held = db.drafts().open(identityId).firstOrNull { it.finalText != null }
        if (draft.status == DraftStatus.FAILED && held != null) {
            val kept = held.copy(incoming = draft.incoming, incomingAt = draft.incomingAt)
            holdLocked(kept, "A new message came in, and there is no new draft: ${draft.error}", alert = true)
            if (unseen != null) autoSendLocked(identityId, chat.key, unseen)
            return
        }
        closeOpenLocked(identityId)
        val offered = (listOfNotNull(held?.finalText) + draft.alternatives).filter { it != draft.text }.distinct()
        val new = draft.copy(alternatives = offered)
        val saved = new.copy(id = db.drafts().insert(new))
        if (unseen != null) {
            // Nobody's contact details go out without the user seeing it.
            val mayGo = held == null && !saved.needsChecking && !ContactMask.isIn(saved.text)
            if (mayGo && autoSendLocked(identityId, chat.key, unseen, saved, chat.messages.last().timestamp)) return
            autoSendLocked(identityId, chat.key, unseen)
        }
        reminders.add(saved)
        notifyFor(saved)
    }

    /** A cap, so that two phones answering by themselves can't go on forever. */
    private suspend fun mayAnswerAlone(identity: Identity, now: Away): Boolean =
        db.autoReplies().count(identity.contactId, isAnswer = true, now.since) < MAX_ANSWERS &&
            db.messages().ownCount(identity.contactId) >= StyleProfiler.MIN_OWN

    /**
     * Sends without a tap, which the user allowed by switching on a note that says so: [answer], or
     * the user's own text if that is null. Checks everything again, because the AI takes seconds.
     * Returns false if nothing was sent.
     */
    private suspend fun autoSendLocked(identityId: Long, chatKey: String, started: Away, answer: Draft? = null, newestAt: Long = 0): Boolean {
        if (!isActive()) return false
        val now = away()?.takeIf { it.since == started.since } ?: return false
        val mode = now.note.activeMode
        if (mode == AwayMode.DRAFT || (answer != null && mode != AwayMode.SEND_AI)) return false

        repo.syncSms(db.contacts().identity(identityId) ?: return false)
        val identity = db.contacts().identity(identityId) ?: return false
        val contact = db.contacts().contact(identity.contactId)?.takeIf { it.enabled } ?: return false
        if (identity.channel.needsCare || !isOn(identity.channel) || repo.isAnswered(identityId) || CaptureStore.openedAt(chatKey) != null) return false
        // An answer must fit the newest message. The user's own text fits any, but once is enough.
        if (answer != null && (CaptureStore.newestAt(chatKey) ?: 0) > newestAt) return false
        if (answer == null && db.autoReplies().count(contact.id, isAnswer = false, now.since) > 0) return false

        val text = answer?.text ?: now.note.ownText.trim()
        // Before sending, so that a crash in between can never send it twice.
        val id = db.autoReplies().insert(AutoReply(identityId = identityId, text = text, sentAt = System.currentTimeMillis(), isAnswer = answer != null))
        if (!ReplySender.send(context, chatKey, text)) {
            db.autoReplies().delete(id)
            return false
        }
        if (answer == null) repo.recordSent(identityId, text, automatic = true)
        else {
            markSentLocked(answer, text, automatic = true)
            notifier.showSentForYou(answer, contact.name)
        }
        return true
    }

    /**
     * Returns null when no draft is wanted any more. Provider errors become a FAILED draft.
     * With a [request], rewrites [previous] the way the user asked. [unseen]: it may be sent without the user reading it.
     */
    private suspend fun generate(draft: Draft, request: String? = null, previous: String = draft.reply, unsent: String? = null, unseen: Boolean = false): Draft? {
        var identity = db.contacts().identity(draft.identityId) ?: return null
        repo.syncSms(identity)
        identity = db.contacts().identity(draft.identityId) ?: return null
        val contact = db.contacts().contact(identity.contactId)?.takeIf { it.enabled } ?: return null
        if (request == null && repo.isAnswered(identity.id)) return null

        val away = away()
        return try {
            val ai = provider()
            val style = profiler.styleFor(contact, ai)
            val history = db.messages().newestForContact(contact.id, 500)
            val byHand = db.messages().writtenByHand(contact.id, 500)
            val own = byHand.filter { it.message.fromMe }.map { it.message.text }
            val habits = WritingHabits.of(if (own.size >= StyleProfiler.MIN_OWN) own else db.messages().ownTexts(200))
            fun natural(text: String) = if (habits?.usesLongDashes == true) text else WritingHabits.withoutLongDashes(text)
            val reply = ai.draftReply(
                DraftContext(
                    contactName = contact.name,
                    channel = identity.channel.label,
                    styleProfile = style.profile,
                    profileIsGeneral = style.isGeneral,
                    examples = StyleProfiler.pickExamples(byHand, draft.incoming),
                    edits = db.drafts().edited(contact.id, 5).map { EditExample(it.text, it.finalText!!) },
                    recent = history.take(RECENT).asReversed().map {
                        PromptLine(it.message.text, it.message.fromMe, it.message.timestamp, it.channel.label)
                    },
                    incoming = draft.incoming,
                    now = System.currentTimeMillis(),
                    zone = ZoneId.systemDefault(),
                    // Notes can hold what the sender should not know, so they need the user to check the reply.
                    contactNotes = contact.notes.takeIf { !unseen },
                    ownerNotes = aboutMe().takeIf { !unseen },
                    habits = habits,
                    unsentReply = unsent,
                    request = request,
                    previousDraft = previous.takeIf { request != null },
                    // Someone should see how a joke will land before it goes out.
                    usualTone = contact.tone.takeIf { !unseen },
                    away = away?.let { AwayContext(it.note.text, it.since, it.until, unseen) },
                ),
            )
            draft.copy(
                intent = reply.intent, urgency = reply.urgency, text = natural(reply.draft), finalText = null, sendAt = null,
                alternatives = reply.alternatives.map(::natural).filter { it.isNotBlank() }.take(2),
                missingInfo = reply.missingInfo,
                lowConfidence = db.messages().ownCount(contact.id) < StyleProfiler.MIN_OWN,
                contextStale = isStale(identity), status = DraftStatus.READY, error = null, awaySince = away?.since,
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
     * Sends [text] through the chat app. Call only from a user tap; [autoSendLocked] is for everything else. Returns false if the chat app
     * no longer accepts a reply from here; nothing was sent then, and the draft stays open.
     */
    suspend fun send(draftId: Long, text: String): Boolean = changing.withLock {
        val draft = db.drafts().get(draftId) ?: return false
        // A double tap must not send twice.
        if (draft.status == DraftStatus.SENT) return true
        if (!ReplySender.send(context, draft.chatKey, text)) return false
        markSentLocked(draft, text)
        // Not here: it asks the AI, and nothing may wait for that.
        scope.launch { reminders.findPromise(draft, text) }
        return true
    }

    private suspend fun markSentLocked(draft: Draft, text: String, automatic: Boolean = false) {
        db.drafts().update(draft.copy(status = DraftStatus.SENT, finalText = text, error = null))
        repo.recordSent(draft.identityId, text, automatic)
        sendLater.cancel(draft.id)
        notifier.cancel(draft.id)
    }

    /** Send was tapped on the notification. If that fails, the notification offers to copy the reply. */
    suspend fun sendFromNotification(draftId: Long) {
        val draft = db.drafts().get(draftId) ?: return
        if (draft.needsInput || holdIfAwayEnded(draftId) || send(draftId, draft.reply)) return
        couldNotSend(draft)
    }

    /** Whether [draft] may still say that the user is away, although they no longer are. */
    fun awayEnded(draft: Draft): Boolean = draft.awaySince != null && draft.awaySince != away()?.since

    /** One tap on a notification sends without a look at the text, so ask once if the text may be out of date. */
    private suspend fun holdIfAwayEnded(draftId: Long): Boolean = changing.withLock {
        val draft = db.drafts().get(draftId)?.takeIf { it.status == DraftStatus.READY || it.status == DraftStatus.SCHEDULED } ?: return false
        if (!awayEnded(draft)) return false
        holdLocked(draft.copy(awaySince = null), AWAY_ENDED, alert = true)
        return true
    }

    private suspend fun couldNotSend(draft: Draft) {
        val identity = db.contacts().identity(draft.identityId) ?: return
        val contact = db.contacts().contact(identity.contactId) ?: return
        notifier.showCouldNotSend(draft, contact.name, identity.channel)
    }

    /**
     * Sends exactly [text] at [at]. Call only from a user tap. Returns false if that is already
     * impossible, in which case a notification offers to copy the reply, or says that MyTwin is off.
     */
    suspend fun schedule(draftId: Long, text: String, at: Long): Boolean = changing.withLock {
        val draft = db.drafts().get(draftId) ?: return false
        if (draft.status == DraftStatus.SCHEDULED) return true
        if (draft.status != DraftStatus.READY || text.isBlank() || draft.hasGap(text)) return false
        val approved = draft.copy(finalText = text, error = null)
        if (!isActive()) {
            holdLocked(approved, TURNED_OFF, alert = true)
            return false
        }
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
        if (!draft.needsInput && !holdIfAwayEnded(draftId)) schedule(draftId, draft.reply, System.currentTimeMillis() + wait)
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
        awaitListener()
        changing.withLock {
            val draft = db.drafts().get(draftId)?.takeIf { it.status == DraftStatus.SCHEDULED } ?: return
            if (!isActive()) return holdLocked(draft, TURNED_OFF, alert = true)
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
                awayEnded(draft) -> AWAY_ENDED
                else -> null
            }
            if (why != null) return holdLocked(if (awayEnded(draft)) draft.copy(awaySince = null) else draft, why, alert = true)

            // Before sending, so that a crash in between can never send it twice.
            val ready = draft.copy(status = DraftStatus.READY, sendAt = null)
            db.drafts().update(ready)
            if (ReplySender.send(context, draft.chatKey, text)) {
                markSentLocked(ready, text)
                scope.launch { reminders.findPromise(draft, text) }
            } else couldNotSend(ready)
        }
    }

    /** An alarm may have started the app. Android then brings back the chats' notifications, and with them the way to reply. */
    private suspend fun awaitListener() {
        if (CaptureStore.listenerConnected.value) return
        MessageListenerService.reconnect(context)
        withTimeoutOrNull(LISTENER_WAIT_MS) { CaptureStore.listenerConnected.first { it } }
    }

    /** Shows every reminder whose time has come. Sends nothing. */
    suspend fun remindDue(now: Long = System.currentTimeMillis()) {
        db.reminders().deleteSettled()
        val due = db.reminders().due(now).ifEmpty { return }
        awaitListener()
        // The phone may have been off until the middle of the night.
        val awake = ReminderTiming.awake(now, ZoneId.systemDefault())
        if (awake > now) return due.forEach { db.reminders().postpone(it.id, awake) }
        due.forEach { if (it.draftId == null) reminders.showPromise(it) else remindOfDraft(it, it.draftId) }
    }

    /** Only if the message is certainly unanswered: a wrong reminder is worse than none. */
    private suspend fun remindOfDraft(reminder: Reminder, draftId: Long) = changing.withLock {
        db.reminders().delete(reminder.id)
        // What comes in during an absence is listed when it ends.
        if (!remindsOfDrafts() || away() != null) return@withLock
        val draft = db.drafts().get(draftId)?.takeIf { it.status == DraftStatus.READY || it.status == DraftStatus.FAILED } ?: return@withLock
        val before = db.contacts().identity(draft.identityId) ?: return@withLock
        if (db.contacts().contact(before.contactId)?.enabled != true || !isOn(before.channel)) return@withLock
        repo.syncSms(before)
        val identity = db.contacts().identity(draft.identityId) ?: return@withLock
        when (repo.answered(identity, draft.incomingAt)) {
            Answered.YES -> dismissLocked(draftId)
            Answered.UNSURE -> Unit
            Answered.NO -> {
                // Updating a notification is silent, a new one is not.
                notifier.cancel(draftId)
                notifyFor(draft, stillWaiting = true)
            }
        }
    }

    /** Android forgets alarms on a restart, an update or a forced stop. Overdue ones ring at once. */
    suspend fun setAlarmsAgain() = db.drafts().scheduled().forEach { sendLater.set(it.id, it.sendAt ?: 0) }

    /** How long the user usually takes to answer this person. */
    suspend fun usualGap(contactId: Long): Long? = ReplyTiming.usualGap(db.messages().writtenByHand(contactId, 500))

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

    private suspend fun notifyFor(draft: Draft, heldBecause: String? = null, stillWaiting: Boolean = false) {
        val identity = db.contacts().identity(draft.identityId) ?: return
        val contact = db.contacts().contact(identity.contactId) ?: return
        val wait = ReplyTiming.suggest(usualGap(contact.id), draft.reply, System.currentTimeMillis() - draft.incomingAt)
        notifier.show(draft, contact.name, identity.channel, wait, heldBecause, stillWaiting)
    }

    /**
     * Runs [replace], which exchanges the whole database, while nothing else can write to it. Drafts being
     * written are given up: afterwards, their person's number may belong to someone else.
     */
    suspend fun <T> whileStopped(replace: suspend () -> T): T = storing.withLock {
        changing.withLock {
            forgetEverything()
            try {
                replace()
            } finally {
                // If it failed, the timed replies are still there.
                withContext(NonCancellable) { setAlarmsAgain() }
            }
        }
    }

    suspend fun forgetEverything() {
        db.drafts().scheduled().forEach { sendLater.cancel(it.id) }
        pending.values.forEach { it.cancel() }
        pending.clear()
        lastScreen.clear()
        notifier.cancelAll()
    }

    companion object {
        const val AWAY_ENDED = "It was written while your away note was on, and that has ended. Check that it still fits."
        const val TURNED_OFF = "MyTwin was turned off."
        const val MAX_ANSWERS = 5
        private const val RECENT = 20
        private const val LISTENER_WAIT_MS = 5_000L
        private const val LATE_MS = 10 * 60 * 1000L
        private const val STALE_MS = 3 * 24 * 60 * 60 * 1000L
    }
}
