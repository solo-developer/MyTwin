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

    fun show(draft: Draft, contactName: String, channel: Channel) {
        // Not a permission check: that permission does not exist before Android 13.
        if (!manager.areNotificationsEnabled()) return
        val failed = draft.status == DraftStatus.FAILED
        val title = if (failed) "No draft for $contactName" else "Reply to $contactName (${channel.label})"
        val body = if (failed) draft.error.orEmpty() else draft.text
        val channelId = if (failed) PROBLEMS else READY
        val b = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open(draft.id))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            // Without its own group, Android bundles waiting drafts and the next one arrives silently.
            .setGroup("draft-${draft.id}")
            .setAllowSystemGeneratedContextualActions(false)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, channelId).setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("Reply draft ready").build(),
            )
        if (!failed) {
            // A draft with gaps must be completed first, so it gets no Send button.
            if (draft.missingInfo.isEmpty()) {
                b.addAction(
                    NotificationCompat.Action.Builder(0, "Send", broadcast(draft.id, DraftActionReceiver.SEND))
                        .setAuthenticationRequired(true).build(),
                )
            }
            b.addAction(0, if (draft.missingInfo.isEmpty()) "Edit" else "Fill in and send", edit(draft.id))
        }
        b.addAction(0, "Dismiss", broadcast(draft.id, DraftActionReceiver.DISMISS))
        manager.notify(TAG, draft.id.toInt(), b.build())
    }

    /** Shown when Send was tapped but the chat app no longer accepts a reply. One tap copies the draft and opens it. */
    fun showCouldNotSend(draft: Draft, contactName: String, channel: Channel) {
        val openChat = PendingIntent.getActivity(
            context, draft.id.toInt(), CopyAndOpenActivity.intent(context, draft.packageName, draft.text),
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

    private fun broadcast(draftId: Long, action: String) = PendingIntent.getBroadcast(
        context, draftId.toInt(),
        Intent(context, DraftActionReceiver::class.java).setAction(action).putExtra(MainActivity.EXTRA_DRAFT, draftId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private companion object {
        const val READY = "drafts_popup"
        const val PROBLEMS = "drafts"
        const val TAG = "draft"
    }
}
