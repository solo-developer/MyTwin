package com.mytwin.data

import android.content.SharedPreferences
import androidx.core.content.edit
import com.mytwin.Edition
import com.mytwin.capture.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How the user writes in general, for people with little history. */
@Serializable
data class GeneralProfile(
    val text: String? = null,
    /** The user edited it, so it must not be rebuilt automatically. */
    val edited: Boolean = false,
    /** How many of the user's messages existed when it was built. */
    val messageCount: Int = 0,
)

/** What the user wants to be reminded of. */
@Serializable
data class ReminderChoice(
    val unanswered: Boolean = true,
    val afterHours: Int = 3,
    /** Off by default: it asks the AI about every reply the user sends. */
    val promises: Boolean = false,
)

class AppPrefs(private val prefs: SharedPreferences) {
    private val _active = MutableStateFlow(prefs.getBoolean(ACTIVE, true))
    /** Whether MyTwin is on. While off it still stores messages, but asks the AI nothing and sends nothing by itself. Change it with AppGraph.setActive. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _channels = MutableStateFlow(readChannels())
    /** Platforms MyTwin reads. All but those that need care are on by default; contacts are what's off by default. */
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

    private val _endedAway = MutableStateFlow(readEndedAway())
    /** The absence the user has just come back from, until they close the list or switch on another note. */
    val endedAway: StateFlow<EndedAway?> = _endedAway.asStateFlow()

    private val _reminders = MutableStateFlow(readReminders())
    val reminders: StateFlow<ReminderChoice> = _reminders.asStateFlow()

    private val _lastBackup = MutableStateFlow(prefs.getLong(LAST_BACKUP, 0))
    /** 0 if there was none. */
    val lastBackup: StateFlow<Long> = _lastBackup.asStateFlow()

    private val _privacyRead = MutableStateFlow(prefs.getBoolean(PRIVACY_READ, false))
    /** Whether the user has been told where their messages go. Asked before anything else in the app. */
    val privacyRead: StateFlow<Boolean> = _privacyRead.asStateFlow()

    /** Where consent is needed, nothing may be read or stored without it. "Delete all data" withdraws it. */
    val mayReadMessages: Boolean get() = !Edition.needsConsent || privacyRead.value

    fun setPrivacyRead() {
        prefs.edit { putBoolean(PRIVACY_READ, true) }
        _privacyRead.value = true
    }

    fun setActive(on: Boolean) {
        prefs.edit { putBoolean(ACTIVE, on) }
        _active.value = on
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

    fun setLastBackup(at: Long) {
        prefs.edit { putLong(LAST_BACKUP, at) }
        _lastBackup.value = at
    }

    fun setReminders(value: ReminderChoice) {
        prefs.edit { putString(REMINDERS, Json.encodeToString(value)) }
        _reminders.value = value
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
        if (old.endMinute != note.endMinute) {
            val until = usualEnd(note.endMinute)
            if (until == null) turnOffAway(inApp = true) else setActiveAway(activeAway.value?.copy(since = active.since, until = until))
        }
    }

    @Synchronized fun deleteAway(id: Long) {
        if (activeAway.value?.noteId == id) turnOffAway(inApp = true)
        setAwayNotes(awayNotes.value.filter { it.id != id })
    }

    /** Only one note is on at a time. */
    @Synchronized fun turnOnAway(id: Long, until: Long) {
        val now = System.currentTimeMillis()
        setActiveAway(ActiveAway(id, now, until, recapFrom = activeAway.value?.takeIf { now < it.until }?.recapFrom ?: now))
        setEndedAway(null)
    }

    /** [inApp]: the user is looking at MyTwin, where the list of who wrote appears by itself. */
    @Synchronized fun turnOffAway(now: Long = System.currentTimeMillis(), inApp: Boolean = false) {
        val active = activeAway.value ?: return
        val name = awayNotes.value.firstOrNull { it.id == active.noteId }?.name.orEmpty()
        setEndedAway(EndedAway(name, active.recapFrom, minOf(now, active.until), announced = inApp))
        setActiveAway(null)
    }

    /** Closes a note whose time is up. [away] doesn't need this: it goes by the clock. */
    @Synchronized fun endAwayIfOver(now: Long = System.currentTimeMillis()) {
        if ((activeAway.value ?: return).until <= now) turnOffAway(now)
    }

    /** Returns false if it was announced already, or closed meanwhile. */
    @Synchronized fun announceEndedAway(ended: EndedAway): Boolean {
        if (ended.announced || endedAway.value != ended) return false
        setEndedAway(ended.copy(announced = true))
        return true
    }

    fun closeEndedAway() = setEndedAway(null)

    /** Switches off the one that is on: it may not be among the new ones. */
    @Synchronized fun replaceAwayNotes(value: List<AwayNote>) {
        setActiveAway(null)
        setEndedAway(null)
        setAwayNotes(value)
    }

    private fun setAwayNotes(value: List<AwayNote>) {
        prefs.edit { putString(AWAY_NOTES, Json.encodeToString(value)) }
        _awayNotes.value = value
    }

    @Synchronized private fun setActiveAway(value: ActiveAway?) {
        prefs.edit { putString(ACTIVE_AWAY, value?.let { Json.encodeToString(it) }) }
        _activeAway.value = value
    }

    @Synchronized private fun setEndedAway(value: EndedAway?) {
        prefs.edit { putString(ENDED_AWAY, value?.let { Json.encodeToString(it) }) }
        _endedAway.value = value
    }

    fun clear() {
        prefs.edit { clear() }
        _active.value = true
        _channels.value = readChannels()
        _screenReading.value = true
        _generalProfile.value = readGeneralProfile()
        _aboutMe.value = null
        _activeAway.value = null
        _endedAway.value = null
        _awayNotes.value = emptyList()
        _reminders.value = ReminderChoice()
        _lastBackup.value = 0
        _privacyRead.value = false
    }

    private fun readGeneralProfile() = GeneralProfile(
        prefs.getString(GENERAL, null), prefs.getBoolean(GENERAL_EDITED, false), prefs.getInt(GENERAL_COUNT, 0),
    )

    private fun readAwayNotes(): List<AwayNote> = prefs.getString(AWAY_NOTES, null)?.let { Json.decodeFromString(it) } ?: emptyList()

    private fun readActiveAway(): ActiveAway? = prefs.getString(ACTIVE_AWAY, null)?.let { Json.decodeFromString(it) }

    private fun readEndedAway(): EndedAway? = prefs.getString(ENDED_AWAY, null)?.let { Json.decodeFromString(it) }

    private fun readReminders(): ReminderChoice = prefs.getString(REMINDERS, null)?.let { Json.decodeFromString(it) } ?: ReminderChoice()

    private fun readChannels() = Edition.channels.filter { prefs.getBoolean(CHANNEL + it.name, !it.needsCare) }.toSet()

    private companion object {
        const val ACTIVE = "active"
        const val CHANNEL = "channel."
        const val SCREEN = "screenReading"
        const val GENERAL = "generalProfile"
        const val GENERAL_EDITED = "generalProfile.edited"
        const val GENERAL_COUNT = "generalProfile.messageCount"
        const val ABOUT_ME = "aboutMe"
        const val AWAY_NOTES = "awayNotes"
        const val ACTIVE_AWAY = "awayNotes.active"
        const val ENDED_AWAY = "awayNotes.ended"
        const val REMINDERS = "reminders"
        const val LAST_BACKUP = "lastBackup"
        const val PRIVACY_READ = "privacyRead"
    }
}
