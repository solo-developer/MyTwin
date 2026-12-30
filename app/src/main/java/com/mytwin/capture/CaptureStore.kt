package com.mytwin.capture

import android.app.Notification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Chats seen since the app started. Memory only: nothing is written to disk in this step. */
object CaptureStore {
    private const val MAX_CHATS = 30
    private const val OWN_REPLY_MS = 10_000L

    private val _chats = MutableStateFlow<List<IncomingChat>>(emptyList())
    val chats = _chats.asStateFlow()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected = _listenerConnected.asStateFlow()

    private val replyActions = java.util.concurrent.ConcurrentHashMap<String, Notification.Action>()

    /** When the user opened a chat in its own app after its last notification, by chat key. */
    private val opened = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Chats whose notification is gone. From then on the user can answer there without MyTwin noticing. */
    private val gone = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val repliedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun put(chat: IncomingChat, replyAction: Notification.Action?) {
        // Always replace: an action left over from an older notification may be dead.
        if (replyAction != null) replyActions[chat.key] = replyAction else replyActions.remove(chat.key)
        opened.remove(chat.key)
        gone.remove(chat.key)
        _chats.update { old -> (listOf(chat) + old.filterNot { it.key == chat.key }).take(MAX_CHATS) }
    }

    fun replyAction(chatKey: String): Notification.Action? = replyActions[chatKey]

    fun newestAt(chatKey: String): Long? = chats.value.firstOrNull { it.key == chatKey }?.messages?.last()?.timestamp

    fun markOpened(chatKey: String) { opened[chatKey] = System.currentTimeMillis() }
    fun openedAt(chatKey: String): Long? = opened[chatKey]
    fun forgetOpened(chatKey: String) { opened.remove(chatKey) }

    fun markReplied(chatKey: String) { repliedAt[chatKey] = System.currentTimeMillis() }

    fun markGone(chatKey: String) {
        // Chat apps also take a notification away because we replied through it. That says nothing about the user.
        if (System.currentTimeMillis() - (repliedAt[chatKey] ?: 0) > OWN_REPLY_MS) gone += chatKey
    }

    /** Whether the chat's newest message is still waiting in its notification, so the user has not been there. */
    fun isWaiting(chatKey: String): Boolean = chatKey !in gone && chats.value.any { it.key == chatKey }

    fun setConnected(connected: Boolean) { _listenerConnected.value = connected }

    fun clear() {
        replyActions.clear()
        opened.clear()
        gone.clear()
        repliedAt.clear()
        _chats.value = emptyList()
    }
}
