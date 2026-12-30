package com.mytwin.capture

import android.app.Notification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Chats seen since the app started. Memory only: nothing is written to disk in this step. */
object CaptureStore {
    private const val MAX_CHATS = 30

    private val _chats = MutableStateFlow<List<IncomingChat>>(emptyList())
    val chats = _chats.asStateFlow()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected = _listenerConnected.asStateFlow()

    private val replyActions = java.util.concurrent.ConcurrentHashMap<String, Notification.Action>()

    /** When the user opened a chat in its own app after its last notification, by chat key. */
    private val opened = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun put(chat: IncomingChat, replyAction: Notification.Action?) {
        // Always replace: an action left over from an older notification may be dead.
        if (replyAction != null) replyActions[chat.key] = replyAction else replyActions.remove(chat.key)
        opened.remove(chat.key)
        _chats.update { old -> (listOf(chat) + old.filterNot { it.key == chat.key }).take(MAX_CHATS) }
    }

    fun replyAction(chatKey: String): Notification.Action? = replyActions[chatKey]

    fun newestAt(chatKey: String): Long? = chats.value.firstOrNull { it.key == chatKey }?.messages?.last()?.timestamp

    fun markOpened(chatKey: String) { opened[chatKey] = System.currentTimeMillis() }
    fun openedAt(chatKey: String): Long? = opened[chatKey]
    fun forgetOpened(chatKey: String) { opened.remove(chatKey) }

    fun setConnected(connected: Boolean) { _listenerConnected.value = connected }

    fun clear() {
        replyActions.clear()
        opened.clear()
        _chats.value = emptyList()
    }
}
