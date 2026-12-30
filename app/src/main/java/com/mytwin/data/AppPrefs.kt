package com.mytwin.data

import android.content.SharedPreferences
import androidx.core.content.edit
import com.mytwin.capture.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppPrefs(private val prefs: SharedPreferences) {
    private val _channels = MutableStateFlow(readChannels())
    /** Platforms MyTwin reads. All on by default; contacts are what's off by default. */
    val channels: StateFlow<Set<Channel>> = _channels.asStateFlow()

    private val _screenReading = MutableStateFlow(prefs.getBoolean(SCREEN, true))
    val screenReading: StateFlow<Boolean> = _screenReading.asStateFlow()

    /** Built from all the user's messages, for people with little history. */
    val generalProfile: String? get() = prefs.getString(GENERAL, null)

    fun setChannel(channel: Channel, on: Boolean) {
        prefs.edit { putBoolean(CHANNEL + channel.name, on) }
        _channels.value = readChannels()
    }

    fun setScreenReading(on: Boolean) {
        prefs.edit { putBoolean(SCREEN, on) }
        _screenReading.value = on
    }

    fun saveGeneralProfile(value: String) = prefs.edit { putString(GENERAL, value) }

    fun clear() {
        prefs.edit { clear() }
        _channels.value = readChannels()
        _screenReading.value = true
    }

    private fun readChannels() = Channel.entries.filter { prefs.getBoolean(CHANNEL + it.name, true) }.toSet()

    private companion object {
        const val CHANNEL = "channel."
        const val SCREEN = "screenReading"
        const val GENERAL = "generalProfile"
    }
}
