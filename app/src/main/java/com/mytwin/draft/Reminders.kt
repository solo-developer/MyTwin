package com.mytwin.draft

import com.mytwin.ai.AiException
import com.mytwin.ai.AiProvider
import com.mytwin.ai.findPromise
import com.mytwin.data.AppDatabase
import com.mytwin.data.AppPrefs
import com.mytwin.data.Draft
import com.mytwin.data.Reminder
import java.time.ZoneId
import java.time.ZonedDateTime

/** Remembers what to remind the user of. [DraftPipeline.remindDue] does the reminding. */
class Reminders(
    private val db: AppDatabase,
    private val prefs: AppPrefs,
    private val notifier: DraftNotifier,
    private val provider: () -> AiProvider,
) {
    /** [draft] waits for the user. */
    suspend fun add(draft: Draft) {
        val choice = prefs.reminders.value
        if (!choice.unanswered) return
        val at = ReminderTiming.unanswered(draft.incomingAt, choice.afterHours, draft.urgency == "high", ZoneId.systemDefault())
        db.reminders().insert(Reminder(identityId = draft.identityId, draftId = draft.id, dueAt = at))
    }

    /** Looks for a promise in [sent], which the user sent with a tap. Without an answer from the AI there is just no reminder. */
    suspend fun findPromise(draft: Draft, sent: String) {
        if (!prefs.reminders.value.promises) return
        val identity = db.contacts().identity(draft.identityId) ?: return
        val contact = db.contacts().contact(identity.contactId)?.takeIf { it.enabled } ?: return
        val now = ZonedDateTime.now()
        val found = try {
            provider().findPromise(contact.name, draft.incoming, sent, now)
        } catch (_: AiException) {
            return
        }
        val at = ReminderTiming.promise(found.remindAt, now) ?: return
        // The user may have deleted this person, or restored a backup, while the AI was working.
        if (found.promise.isBlank() || !prefs.reminders.value.promises || db.contacts().identity(identity.id)?.externalKey != identity.externalKey) return
        db.reminders().insert(Reminder(identityId = identity.id, text = found.promise.trim().take(MAX_CHARS), dueAt = at))
    }

    suspend fun showPromise(reminder: Reminder) {
        val identity = db.contacts().identity(reminder.identityId) ?: return
        val contact = db.contacts().contact(identity.contactId) ?: return
        db.reminders().shown(reminder.id, System.currentTimeMillis())
        notifier.showPromise(reminder, contact.name)
    }

    suspend fun done(id: Long) {
        db.reminders().delete(id)
        notifier.cancelPromise(id)
    }

    /** Again at the same time tomorrow. */
    suspend fun tomorrow(id: Long) {
        db.reminders().postpone(id, ReminderTiming.awake(ZonedDateTime.now().plusDays(1).toInstant().toEpochMilli(), ZoneId.systemDefault()))
        notifier.cancelPromise(id)
    }

    private companion object { const val MAX_CHARS = 200 }
}
