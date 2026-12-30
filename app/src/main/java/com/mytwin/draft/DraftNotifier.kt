package com.mytwin.draft

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.mytwin.R
import com.mytwin.capture.Channel
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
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
    }

    fun time(at: Long): String = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(at))

    /** [wait] is the suggested delay for sending later. [heldBecause] says why a timed reply did not go out. */
    fun show(draft: Draft, contactName: String, channel: Channel, wait: Long, heldBecause: String? = null) {
        // Not a permission check: that permission does not exist before Android 13.
        if (!manager.areNotificationsEnabled()) return
        val failed = draft.status == DraftStatus.FAILED
        val scheduled = draft.status == DraftStatus.SCHEDULED
        val title = when {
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

    fun cancelAll() = manager.activeNotifications.filter { it.tag == TAG }.forEach { manager.cancel(TAG, it.id) }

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
    }
}
