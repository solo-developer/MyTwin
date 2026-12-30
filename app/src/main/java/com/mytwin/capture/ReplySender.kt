package com.mytwin.capture

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** Sends a reply through the chat app's own notification action. Only DraftPipeline may decide to call it. */
object ReplySender {

    fun findReplyAction(notification: Notification): Notification.Action? {
        val actions = notification.actions.orEmpty().toList() +
            Notification.WearableExtender(notification).actions
        val replyable = actions.filter { a -> a.remoteInputs.orEmpty().any { it.allowFreeFormInput } }
        return replyable.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY }
            ?: replyable.firstOrNull()
    }

    /** Returns false if the chat app's reply action is gone. Nothing has been sent in that case. */
    fun send(context: Context, chatKey: String, text: String): Boolean {
        require(text.isNotBlank()) { "Refusing to send an empty reply" }
        val action = CaptureStore.replyAction(chatKey) ?: return false
        // Before sending: the chat app may take its notification away at once.
        CaptureStore.markReplied(chatKey)
        return fillAndSend(context, action, text)
    }

    private fun fillAndSend(context: Context, action: Notification.Action, text: String): Boolean {
        val inputs = action.remoteInputs ?: return false
        val results = Bundle()
        inputs.filter { it.allowFreeFormInput }.forEach { results.putCharSequence(it.resultKey, text) }
        val fillIn = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, fillIn, results)
        RemoteInput.setResultsSource(fillIn, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return try {
            action.actionIntent.send(context, 0, fillIn)
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        }
    }

    /** The fallback when [send] returns false. Needs a visible screen: Android blocks it otherwise. */
    fun copyAndOpen(context: Context, packageName: String, text: String): Boolean {
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("MyTwin draft", text))
        return open(context, packageName)
    }

    private fun open(context: Context, packageName: String): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return false
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    /** Opens the chat app itself: Android offers no way to open one chat in it. */
    fun openApp(context: Context, channel: Channel): Boolean {
        val packages = if (channel == Channel.SMS) listOfNotNull(Channel.defaultSmsPackage(context)) else channel.packages
        return packages.any { open(context, it) }
    }
}
