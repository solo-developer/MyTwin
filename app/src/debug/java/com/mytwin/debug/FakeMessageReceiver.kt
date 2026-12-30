package com.mytwin.debug

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import com.mytwin.R
import com.mytwin.capture.MessageListenerService

/**
 * Posts a notification shaped like a chat app's, for testing without real accounts:
 * adb shell am broadcast -n com.mytwin/.debug.FakeMessageReceiver --es channel WHATSAPP --es sender Asha --es text Hello
 */
class FakeMessageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val channel = intent.getStringExtra("channel") ?: "WHATSAPP"
        val sender = intent.getStringExtra("sender") ?: "Asha"
        val text = intent.getStringExtra("text") ?: "Hello"
        val group = intent.getStringExtra("group")

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("fake", "Imitation chats", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val id = (channel + sender).hashCode()
        val reply = PendingIntent.getBroadcast(
            context, id,
            Intent(context, FakeReplyReceiver::class.java).putExtra("channel", channel).putExtra("sender", sender),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("You").build())
            .addMessage(text, System.currentTimeMillis(), Person.Builder().setName(sender).build())
        if (group != null) style.setGroupConversation(true).setConversationTitle(group)

        manager.notify(
            "$channel-$sender", id,
            NotificationCompat.Builder(context, "fake")
                .setSmallIcon(R.drawable.ic_notification)
                .setStyle(style)
                .addExtras(android.os.Bundle().apply {
                    putString(MessageListenerService.EXTRA_FAKE_CHANNEL, channel)
                })
                .addAction(
                    NotificationCompat.Action.Builder(0, "Reply", reply)
                        .addRemoteInput(RemoteInput.Builder("reply_text").setLabel("Reply").build())
                        .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                        .build(),
                )
                .build(),
        )
    }
}

/** Stands in for the chat app receiving the reply. Logging is fine here: the content is made up. */
class FakeReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence("reply_text")
        val sender = intent.getStringExtra("sender")
        Log.i("MyTwinFake", "${intent.getStringExtra("channel")} reply to $sender: $text")
        replies += sender to text?.toString()
    }

    companion object {
        val replies = java.util.concurrent.CopyOnWriteArrayList<Pair<String?, String?>>()
    }
}
