package com.mytwin.capture

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.mytwin.BuildConfig
import com.mytwin.Edition
import com.mytwin.MyTwinApp
import kotlinx.coroutines.launch

/** Receives notifications from the supported chat apps. Never logs message text. */
class MessageListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        // Pick up messages that arrived while we were not running.
        runCatching { activeNotifications }.getOrNull()?.forEach(::handle)
        // Last: a timed reply waits for this, and must see those messages first.
        CaptureStore.setConnected(true)
        val graph = (application as MyTwinApp).graph
        graph.scope.launch { graph.pipeline.setAlarmsAgain() }
    }

    override fun onListenerDisconnected() {
        CaptureStore.setConnected(false)
        reconnect(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification, ranking: RankingMap?, reason: Int) {
        val channel = channelOf(sbn) ?: return
        val key = NotificationParser.parse(sbn.toRaw(channel))?.key ?: return
        CaptureStore.markGone(key)
        // Chat apps take their notification away when the chat is opened, also on a linked computer.
        if (reason == REASON_APP_CANCEL || reason == REASON_APP_CANCEL_ALL || reason == REASON_CLICK) CaptureStore.markOpened(key)
    }

    private fun handle(sbn: StatusBarNotification) {
        val graph = (application as MyTwinApp).graph
        if (!graph.prefs.mayReadMessages) return
        val channel = channelOf(sbn)?.takeIf { it in graph.prefs.channels.value } ?: return
        val chat = NotificationParser.parse(sbn.toRaw(channel)) ?: return
        if (chat.isGroup) return
        CaptureStore.put(chat, ReplySender.findReplyAction(sbn.notification))
        graph.pipeline.onIncoming(chat)
    }

    private fun channelOf(sbn: StatusBarNotification): Channel? {
        if (BuildConfig.DEBUG && sbn.packageName == packageName) {
            // Debug builds can post imitation chat notifications; see FakeMessageReceiver.
            val fake = sbn.notification.extras.getString(EXTRA_FAKE_CHANNEL) ?: return null
            return Edition.channels.firstOrNull { it.name == fake }
        }
        return Channel.forPackage(sbn.packageName, if (Channel.SMS in Edition.channels) Channel.defaultSmsPackage(this) else null)
            ?.takeIf { it in Edition.channels }
    }

    private fun StatusBarNotification.toRaw(channel: Channel): RawNotification {
        val n = notification
        val extras = n.extras
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        return RawNotification(
            channel = channel,
            packageName = packageName,
            chatId = n.shortcutId ?: tag,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            postedAt = postTime,
            isGroupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            isGroupConversation = style?.isGroupConversation
                ?: extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION),
            conversationTitle = style?.conversationTitle?.toString(),
            ownName = style?.user?.name?.toString(),
            messages = style?.messages.orEmpty().map {
                RawMessage(it.person?.name?.toString(), it.text?.toString().orEmpty(), it.timestamp)
            },
            hasReplyAction = ReplySender.findReplyAction(n) != null,
        )
    }

    companion object {
        const val EXTRA_FAKE_CHANNEL = "mytwin.fake_channel"

        /** Android sometimes leaves an allowed listener unconnected, e.g. after a slow start following a reboot. */
        fun reconnect(context: Context) {
            val me = ComponentName(context, MessageListenerService::class.java)
            val allowed = context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(me)
            if (allowed && !CaptureStore.listenerConnected.value) requestRebind(me)
        }
    }
}
