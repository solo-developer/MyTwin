package com.mytwin.draft

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.mytwin.Edition
import com.mytwin.R
import com.mytwin.capture.Channel
import com.mytwin.data.Away
import com.mytwin.data.AwayMode
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import com.mytwin.data.Reminder
import com.mytwin.ui.EditReplyActivity
import com.mytwin.ui.MainActivity

class DraftNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        // Android never lets an app raise an existing channel's importance, hence a second one.
        manager.createNotificationChannel(
            NotificationChannel(READY, "Reply drafts", NotificationManager.IMPORTANCE_HIGH),
        )
        manager.createNotificationChannel(
            NotificationChannel(PROBLEMS, "Draft problems", NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.createNotificationChannel(NotificationChannel(AWAY, "Away note is on", NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel(PROMISE, "Things you promised", NotificationManager.IMPORTANCE_DEFAULT))
        manager.createNotificationChannel(NotificationChannel(RECAP, "Who wrote while you were away", NotificationManager.IMPORTANCE_DEFAULT))
        if (Edition.canAutoSend) manager.createNotificationChannel(NotificationChannel(SENT, "Replies sent for you", NotificationManager.IMPORTANCE_LOW))
    }

    /** Says that a note is on, so that it isn't forgotten, and lets the user switch it off. */
    fun showAway(away: Away?) {
        val left = (away?.until ?: 0) - System.currentTimeMillis()
        if (away == null || left <= 0) return manager.cancel(AWAY, 0)
        val off = PendingIntent.getBroadcast(
            context, 0, Intent(context, DraftActionReceiver::class.java).setAction(DraftActionReceiver.AWAY_OFF),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val what = when (away.note.activeMode) {
            AwayMode.DRAFT -> "Drafts mention it. Nothing is sent without your tap."
            AwayMode.SEND_TEXT -> "Your text is sent once to each person who writes."
            AwayMode.SEND_AI -> "The AI answers by itself."
        }
        manager.notify(
            AWAY, 0,
            NotificationCompat.Builder(context, AWAY).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("${away.note.name} is on until ${time(away.until)}").setContentText(what)
                .setContentIntent(openDrafts()).setOngoing(true).setSilent(true).setTimeoutAfter(left)
                .setGroup(AWAY).addAction(0, "Turn off", off).build(),
        )
    }

    /** The user is back. The list itself is at the top of Drafts. */
    fun showRecap(people: List<RecapPerson>) {
        if (people.isEmpty()) return
        val waiting = people.filter { it.answered == Answered.NO }.map { it.name }
        val title = "While you were away: ${if (people.size == 1) "1 person" else "${people.size} people"} wrote"
        val body = when {
            waiting.isNotEmpty() -> "${joinNames(waiting)} still ${if (waiting.size == 1) "needs" else "need"} an answer."
            people.all { it.answered == Answered.YES } -> "Everyone has an answer."
            else -> "You may have answered them already."
        }
        manager.notify(
            RECAP, 0,
            NotificationCompat.Builder(context, RECAP).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(openDrafts()).setAutoCancel(true).setGroup(RECAP)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(NotificationCompat.Builder(context, RECAP).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).build())
                .build(),
        )
    }

    fun showPromise(reminder: Reminder, contactName: String) {
        fun action(name: String) = PendingIntent.getBroadcast(
            context, reminder.id.toInt(),
            Intent(context, DraftActionReceiver::class.java).setAction(name).putExtra(DraftActionReceiver.EXTRA_REMINDER, reminder.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            PROMISE, reminder.id.toInt(),
            NotificationCompat.Builder(context, PROMISE).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("You promised $contactName").setContentText(reminder.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.text))
                .setContentIntent(openDrafts()).setAutoCancel(true).setGroup("promise-${reminder.id}")
                .addAction(0, "Done", action(DraftActionReceiver.PROMISE_DONE))
                .addAction(0, "Tomorrow", action(DraftActionReceiver.PROMISE_TOMORROW))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(NotificationCompat.Builder(context, PROMISE).setSmallIcon(R.drawable.ic_notification).setContentTitle("Reminder").build())
                .build(),
        )
    }

    fun cancelPromise(id: Long) = manager.cancel(PROMISE, id.toInt())

    fun cancelRecap() = manager.cancel(RECAP, 0)

    /** The only sign of a reply that nobody read before it went out. */
    fun showSentForYou(draft: Draft, contactName: String) {
        val body = draft.incoming.joinToString("\n") + "\n\nYou: ${draft.text}"
        manager.notify(
            TAG, draft.id.toInt(),
            NotificationCompat.Builder(context, SENT).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Sent to $contactName for you").setContentText("You: ${draft.text}")
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(open(draft.id)).setAutoCancel(true).setSilent(true).setGroup("draft-${draft.id}")
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(NotificationCompat.Builder(context, SENT).setSmallIcon(R.drawable.ic_notification).setContentTitle("Reply sent for you").build())
                .build(),
        )
    }

    fun time(at: Long): String = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(at))

    /**
     * [wait] is the suggested delay for sending later. [heldBecause] says why a timed reply did not go out.
     * [stillWaiting]: this reminds of a draft that was shown before.
     */
    fun show(draft: Draft, contactName: String, channel: Channel, wait: Long, heldBecause: String? = null, stillWaiting: Boolean = false) {
        // Not a permission check: that permission does not exist before Android 13.
        if (!manager.areNotificationsEnabled()) return
        val failed = draft.status == DraftStatus.FAILED
        val scheduled = draft.status == DraftStatus.SCHEDULED
        val title = when {
            stillWaiting -> "$contactName is still waiting for a reply"
            failed -> "No draft for $contactName"
            scheduled -> "Sending to $contactName at ${time(draft.sendAt ?: 0)}"
            heldBecause != null -> "Not sent to $contactName yet"
            else -> "Reply to $contactName (${channel.label})"
        }
        val body = if (failed) draft.error.orEmpty() else listOfNotNull(heldBecause, draft.reply).joinToString("\n")
        val channelId = if (failed) PROBLEMS else READY
        val b = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open(draft.id))
            // A scheduled reply keeps its notification until it is sent, so it can always be stopped.
            .setAutoCancel(!scheduled)
            .setOngoing(scheduled)
            .setSilent(scheduled)
            .setOnlyAlertOnce(true)
            // Without its own group, Android bundles waiting drafts and the next one arrives silently.
            .setGroup("draft-${draft.id}")
            .setAllowSystemGeneratedContextualActions(false)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, channelId).setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(if (scheduled) "Reply scheduled" else "Reply draft ready").build(),
            )
        fun unlocked(label: String, intent: PendingIntent) =
            NotificationCompat.Action.Builder(0, label, intent).setAuthenticationRequired(true).build()
        val dismiss = broadcast(draft.id, DraftActionReceiver.DISMISS)
        val send = broadcast(draft.id, DraftActionReceiver.SEND)
        // Android shows three buttons at most.
        when {
            failed -> b.addAction(0, "Dismiss", dismiss)
            scheduled -> b.addAction(unlocked("Send now", send)).addAction(0, "Edit", edit(draft.id))
                .addAction(0, "Cancel", broadcast(draft.id, DraftActionReceiver.UNSCHEDULE))
            // A draft with gaps must be completed first, so it gets no Send button.
            draft.needsInput -> b.addAction(0, "Fill in and send", edit(draft.id)).addAction(0, "Dismiss", dismiss).setDeleteIntent(dismiss)
            else -> b.addAction(unlocked("Send", send))
                .addAction(unlocked("Send in ~${ReplyTiming.label(wait)}", broadcast(draft.id, DraftActionReceiver.SCHEDULE, wait)))
                .addAction(0, "Edit", edit(draft.id)).setDeleteIntent(dismiss)
        }
        manager.notify(TAG, draft.id.toInt(), b.build())
    }

    /** Shown when Send was tapped but the chat app no longer accepts a reply. One tap copies the draft and opens it. */
    fun showCouldNotSend(draft: Draft, contactName: String, channel: Channel) {
        val openChat = PendingIntent.getActivity(
            context, draft.id.toInt(), CopyAndOpenActivity.intent(context, draft.packageName, draft.reply),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = "Tap to copy your reply and open ${channel.label}, then paste it in the chat."
        manager.notify(
            TAG, draft.id.toInt(),
            NotificationCompat.Builder(context, READY).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Not sent to $contactName")
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(openChat).setAutoCancel(true).build(),
        )
    }

    fun isShowing(draftId: Long) = manager.activeNotifications.any { it.tag == TAG && it.id == draftId.toInt() }

    fun cancel(draftId: Long) = manager.cancel(TAG, draftId.toInt())

    fun cancelAll() = manager.activeNotifications.filter { it.tag == TAG || it.tag == PROMISE }.forEach { manager.cancel(it.tag, it.id) }

    private fun openDrafts() = PendingIntent.getActivity(
        context, -1,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_SHOW_DRAFTS, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun open(draftId: Long) = PendingIntent.getActivity(
        context, draftId.toInt(),
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_DRAFT, draftId)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun edit(draftId: Long) = PendingIntent.getActivity(
        context, draftId.toInt(), EditReplyActivity.intent(context, draftId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun broadcast(draftId: Long, action: String, wait: Long = 0) = PendingIntent.getBroadcast(
        context, draftId.toInt(),
        Intent(context, DraftActionReceiver::class.java).setAction(action)
            .putExtra(MainActivity.EXTRA_DRAFT, draftId).putExtra(DraftActionReceiver.EXTRA_WAIT, wait),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private companion object {
        const val READY = "drafts_popup"
        const val PROBLEMS = "drafts"
        const val TAG = "draft"
        const val AWAY = "away"
        const val PROMISE = "promise"
        const val RECAP = "away_recap"
        const val SENT = "sent_for_you"
    }
}
