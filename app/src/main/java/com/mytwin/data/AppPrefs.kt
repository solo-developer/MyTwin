package com.mytwin.data

import android.content.SharedPreferences
import androidx.core.content.edit
import com.mytwin.Edition
import com.mytwin.capture.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** How the user writes in general, for people with little history. */
data class GeneralProfile(
    val text: String? = null,
    /** The user edited it, so it must not be rebuilt automatically. */
    val edited: Boolean = false,
    /** How many of the user's messages existed when it was built. */
    val messageCount: Int = 0,
)

class AppPrefs(private val prefs: SharedPreferences) {
    private val _channels = MutableStateFlow(readChannels())
    /** Platforms MyTwin reads. All on by default; contacts are what's off by default. */
    val channels: StateFlow<Set<Channel>> = _channels.asStateFlow()

    private val _screenReading = MutableStateFlow(prefs.getBoolean(SCREEN, true))
    val screenReading: StateFlow<Boolean> = _screenReading.asStateFlow()

    private val _generalProfile = MutableStateFlow(readGeneralProfile())
    val generalProfile: StateFlow<GeneralProfile> = _generalProfile.asStateFlow()

    private val _aboutMe = MutableStateFlow(prefs.getString(ABOUT_ME, null))
    /** Facts the user wrote down about themselves, for the AI to use in every draft. */
    val aboutMe: StateFlow<String?> = _aboutMe.asStateFlow()

    private val _awayNotes = MutableStateFlow(readAwayNotes())
    val awayNotes: StateFlow<List<AwayNote>> = _awayNotes.asStateFlow()

    private val _activeAway = MutableStateFlow(readActiveAway())
    /** The away note that was switched on last. It may have ended since: use [away] to know. */
    val activeAway: StateFlow<ActiveAway?> = _activeAway.asStateFlow()

    private val _privacyRead = MutableStateFlow(prefs.getBoolean(PRIVACY_READ, false))
    /** Whether the user has been told where their messages go. Asked before anything else in the app. */
    val privacyRead: StateFlow<Boolean> = _privacyRead.asStateFlow()

    /** Where consent is needed, nothing may be read or stored without it. "Delete all data" withdraws it. */
    val mayReadMessages: Boolean get() = !Edition.needsConsent || privacyRead.value

    fun setPrivacyRead() {
        prefs.edit { putBoolean(PRIVACY_READ, true) }
        _privacyRead.value = true
    }

    fun setChannel(channel: Channel, on: Boolean) {
        prefs.edit { putBoolean(CHANNEL + channel.name, on) }
        _channels.value = readChannels()
    }

    fun setScreenReading(on: Boolean) {
        prefs.edit { putBoolean(SCREEN, on) }
        _screenReading.value = on
    }

    fun setGeneralProfile(value: GeneralProfile) {
        prefs.edit {
            putString(GENERAL, value.text)
            putBoolean(GENERAL_EDITED, value.edited)
            putInt(GENERAL_COUNT, value.messageCount)
        }
        _generalProfile.value = value
    }

    fun setAboutMe(value: String?) {
        prefs.edit { putString(ABOUT_ME, value) }
        _aboutMe.value = value
    }

    /** The away note that is on, if any. It ends by the clock, so nothing has to run at that moment. */
    fun away(now: Long = System.currentTimeMillis()): Away? {
        val active = activeAway.value?.takeIf { now < it.until } ?: return null
        val note = awayNotes.value.firstOrNull { it.id == active.noteId } ?: return null
        return Away(note, active.since, active.until)
    }

    /** Adds the note if its id is 0. A note that is on changes at once, also when it ends. */
    @Synchronized fun saveAway(note: AwayNote) {
        val old = awayNotes.value.firstOrNull { it.id == note.id }
        if (old == null) return setAwayNotes(awayNotes.value + note.copy(id = (awayNotes.value.maxOfOrNull { it.id } ?: 0) + 1))
        setAwayNotes(awayNotes.value.map { if (it.id == note.id) note else it })
        val active = away()?.takeIf { it.note.id == note.id } ?: return
        // Moved to a time that has passed: it is over.
        if (old.endMinute != note.endMinute) setActiveAway(usualEnd(note.endMinute)?.let { ActiveAway(note.id, active.since, it) })
    }

    @Synchronized fun deleteAway(id: Long) {
        if (activeAway.value?.noteId == id) setActiveAway(null)
        setAwayNotes(awayNotes.value.filter { it.id != id })
    }

    /** Only one note is on at a time. */
    fun turnOnAway(id: Long, until: Long) = setActiveAway(ActiveAway(id, System.currentTimeMillis(), until))

    fun turnOffAway() = setActiveAway(null)

    private fun setAwayNotes(value: List<AwayNote>) {
        prefs.edit { putString(AWAY_NOTES, Json.encodeToString(value)) }
        _awayNotes.value = value
    }

    @Synchronized private fun setActiveAway(value: ActiveAway?) {
        prefs.edit { putString(ACTIVE_AWAY, value?.let { Json.encodeToString(it) }) }
        _activeAway.value = value
    }

    fun clear() {
        prefs.edit { clear() }
        _channels.value = readChannels()
        _screenReading.value = true
        _generalProfile.value = readGeneralProfile()
        _aboutMe.value = null
        _activeAway.value = null
        _awayNotes.value = emptyList()
        _privacyRead.value = false
    }

    private fun readGeneralProfile() = GeneralProfile(
        prefs.getString(GENERAL, null), prefs.getBoolean(GENERAL_EDITED, false), prefs.getInt(GENERAL_COUNT, 0),
    )

    private fun readAwayNotes(): List<AwayNote> = prefs.getString(AWAY_NOTES, null)?.let { Json.decodeFromString(it) } ?: emptyList()

    private fun readActiveAway(): ActiveAway? = prefs.getString(ACTIVE_AWAY, null)?.let { Json.decodeFromString(it) }

    private fun readChannels() = Edition.channels.filter { prefs.getBoolean(CHANNEL + it.name, true) }.toSet()

    private companion object {
        const val CHANNEL = "channel."
        const val SCREEN = "screenReading"
        const val GENERAL = "generalProfile"
        const val GENERAL_EDITED = "generalProfile.edited"
        const val GENERAL_COUNT = "generalProfile.messageCount"
        const val ABOUT_ME = "aboutMe"
        const val AWAY_NOTES = "awayNotes"
        const val ACTIVE_AWAY = "awayNotes.active"
        const val PRIVACY_READ = "privacyRead"
    }
}
