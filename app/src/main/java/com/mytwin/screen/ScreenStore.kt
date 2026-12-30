package com.mytwin.screen

import com.mytwin.capture.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Latest screen-reading result per app, in memory only. */
object ScreenStore {
    private val _connected = MutableStateFlow(false)
    val connected = _connected.asStateFlow()

    private val _results = MutableStateFlow<Map<Channel, ReadResult>>(emptyMap())
    val results = _results.asStateFlow()

    /** When on, the next chat screen opened in each app is also saved as a masked layout. */
    val saveLayouts = MutableStateFlow(false)

    private val _savedLayouts = MutableStateFlow<Set<Channel>>(emptySet())
    val savedLayouts = _savedLayouts.asStateFlow()

    fun setConnected(value: Boolean) { _connected.value = value }

    fun put(channel: Channel, result: ReadResult) {
        // Keep the last useful result when the user goes back to the chat list.
        if (result is ReadResult.NotAChat && _results.value[channel] != null) return
        _results.value += channel to result
    }

    fun markSaved(channel: Channel) { _savedLayouts.value += channel }

    fun clear() {
        _results.value = emptyMap()
        _savedLayouts.value = emptySet()
    }
}
