package com.mytwin.draft

import com.mytwin.ai.AiException
import com.mytwin.ai.AiProvider
import com.mytwin.ai.DraftContext
import com.mytwin.ai.EditExample
import com.mytwin.ai.PromptBuilder
import com.mytwin.ai.PromptLine
import com.mytwin.ai.draftReply
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.capture.IncomingChat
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val waitMs: Long = 5_000,
) {
    private val storing = Mutex()
    /** Held whenever a draft's status changes, so that a sent or closed draft can't be reopened. */
    private val changing = Mutex()
    private val pending = ConcurrentHashMap<Long, Job>()
    private val lastScreen = ConcurrentHashMap<Channel, ScreenChat>()

    fun onIncoming(chat: IncomingChat): Job = scope.launch {
        val identity = storing.withLock { repo.recordIncoming(chat) } ?: return@launch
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
        val draft = generate(base) ?: return
        changing.withLock {
            closeOpenLocked(identityId)
            val id = db.drafts().insert(draft)
            notifyFor(draft.copy(id = id))
        }
    }

    /**
     * Returns null when no draft is wanted any more. Provider errors become a FAILED draft.
     * With a [request], rewrites [previous] the way the user asked.
     */
    private suspend fun generate(draft: Draft, request: String? = null, previous: String = draft.text): Draft? {
        var identity = db.contacts().identity(draft.identityId) ?: return null
        repo.syncSms(identity)
        identity = db.contacts().identity(draft.identityId) ?: return null
        val contact = db.contacts().contact(identity.contactId)?.takeIf { it.enabled } ?: return null
        if (request == null && repo.isAnswered(identity.id)) return null

        return try {
            val ai = provider()
            val style = profiler.styleFor(contact, ai)
            val history = db.messages().newestForContact(contact.id, 500)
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
                        request = request,
                        previousDraft = previous.takeIf { request != null },
                    ),
                ),
            )
            draft.copy(
                intent = reply.intent, urgency = reply.urgency, text = reply.draft,
                alternatives = reply.alternatives.filter { it.isNotBlank() }.take(2), missingInfo = reply.missingInfo,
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
        db.drafts().update(draft.copy(status = DraftStatus.SENT, finalText = text))
        repo.recordSent(draft.identityId, text)
        notifier.cancel(draft.id)
        return true
    }

    /** Send was tapped on the notification. If that fails, the notification offers to copy the reply. */
    suspend fun sendFromNotification(draftId: Long) {
        val draft = db.drafts().get(draftId) ?: return
        if (draft.missingInfo.isNotEmpty() || send(draftId, draft.text)) return
        val identity = db.contacts().identity(draft.identityId) ?: return
        val contact = db.contacts().contact(identity.contactId) ?: return
        notifier.showCouldNotSend(draft, contact.name, identity.channel)
    }

    suspend fun dismiss(draftId: Long) = changing.withLock {
        db.drafts().dismiss(listOf(draftId))
        notifier.cancel(draftId)
    }

    private suspend fun closeOpen(identityId: Long) = changing.withLock { closeOpenLocked(identityId) }

    private suspend fun closeOpenLocked(identityId: Long) {
        val open = db.drafts().openIds(identityId)
        db.drafts().dismiss(open)
        open.forEach(notifier::cancel)
    }

    private suspend fun notifyFor(draft: Draft) {
        val identity = db.contacts().identity(draft.identityId) ?: return
        val contact = db.contacts().contact(identity.contactId) ?: return
        notifier.show(draft, contact.name, identity.channel)
    }

    fun forgetEverything() {
        pending.values.forEach { it.cancel() }
        pending.clear()
        lastScreen.clear()
        notifier.cancelAll()
    }

    private companion object {
        const val RECENT = 20
        const val STALE_MS = 3 * 24 * 60 * 60 * 1000L
    }
}
