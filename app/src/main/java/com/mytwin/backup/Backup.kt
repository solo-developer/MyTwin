package com.mytwin.backup

import android.database.SQLException
import androidx.room.withTransaction
import com.mytwin.Edition
import com.mytwin.data.AppDatabase
import com.mytwin.data.AppPrefs
import com.mytwin.data.AutoReply
import com.mytwin.data.AwayNote
import com.mytwin.data.Contact
import com.mytwin.data.Draft
import com.mytwin.data.GeneralProfile
import com.mytwin.data.Identity
import com.mytwin.data.MessageRepo
import com.mytwin.data.Reminder
import com.mytwin.data.ReminderChoice
import com.mytwin.data.Source
import com.mytwin.data.StoredMessage
import com.mytwin.draft.DraftPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** One line of a backup. People come before their chats, and chats before what is in them. */
@Serializable
private sealed interface Line {
    @Serializable @SerialName("settings")
    data class Settings(
        val aboutMe: String?, val generalProfile: GeneralProfile, val awayNotes: List<AwayNote>,
        val channelsOff: List<String>, val reminders: ReminderChoice,
        /** Backups from before Teams don't have it. Needed for platforms that are off at first. */
        val channelsOn: List<String> = emptyList(),
    ) : Line
    @Serializable @SerialName("contact") data class OfContact(val it: Contact) : Line
    @Serializable @SerialName("chat") data class OfIdentity(val it: Identity) : Line
    @Serializable @SerialName("message") data class OfMessage(val it: StoredMessage) : Line
    @Serializable @SerialName("draft") data class OfDraft(val it: Draft) : Line
    @Serializable @SerialName("autoReply") data class OfAutoReply(val it: AutoReply) : Line
    @Serializable @SerialName("promise") data class OfPromise(val it: Reminder) : Line
}

/**
 * Everything worth moving to another phone, in one file locked with a password. Leaves out the AI
 * provider with its key, and what only means something right now: open drafts, timed replies and the
 * away note that is on.
 */
class Backup(
    private val db: AppDatabase,
    private val prefs: AppPrefs,
    private val pipeline: DraftPipeline,
    /** Tests use fewer, to be quick. */
    private val rounds: Int = BackupCrypto.ROUNDS,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun create(password: String): ByteArray = withContext(Dispatchers.IO) { BackupCrypto.seal(write(), password, rounds) }

    private suspend fun write(): ByteArray {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).bufferedWriter().use { out ->
            fun add(line: Line) { out.write(json.encodeToString(Line.serializer(), line)); out.write("\n") }
            add(
                Line.Settings(
                    prefs.aboutMe.value, prefs.generalProfile.value, prefs.awayNotes.value,
                    (Edition.channels - prefs.channels.value).map { it.name }, prefs.reminders.value,
                    prefs.channels.value.map { it.name },
                ),
            )
            // In one transaction, so that a message coming in meanwhile can't leave half of itself behind.
            db.withTransaction {
                val all = db.backup()
                all.contacts().forEach { add(Line.OfContact(it)) }
                all.identities().forEach { add(Line.OfIdentity(it)) }
                var last = 0L
                while (true) {
                    val page = all.messages(last, PAGE).ifEmpty { break }
                    page.forEach { add(Line.OfMessage(it)) }
                    last = page.last().id
                }
                all.sentDrafts().forEach { add(Line.OfDraft(it)) }
                all.autoReplies().forEach { add(Line.OfAutoReply(it)) }
                all.promises().forEach { add(Line.OfPromise(it)) }
            }
        }
        return bytes.toByteArray()
    }

    /**
     * Replaces everything in MyTwin with what is in [file], and returns how many people it holds.
     * Nothing changes if the file can't be read completely. The AI provider stays as it is.
     */
    suspend fun restore(file: ByteArray, password: String): Int = withContext(Dispatchers.IO) {
        val content = BackupCrypto.open(file, password)
        // Once without touching anything, to be sure that every line can be read.
        val settings = try {
            var found: Line.Settings? = null
            content.lines { if (it is Line.Settings) found = it }
            found ?: throw BackupException(NOT_COMPLETE)
        } catch (_: SerializationException) {
            throw BackupException(NOT_COMPLETE)
        } catch (_: IOException) {
            throw BackupException(NOT_COMPLETE)
        }
        val people = try {
            pipeline.whileStopped {
                db.withTransaction {
                    db.backup().deleteAll()
                    insert(content)
                    db.backup().deleteContactsWithoutChats()
                    db.backup().contacts().size
                }
            }
        } catch (_: SQLException) {
            throw BackupException("The backup couldn't be restored. Nothing was changed.")
        }
        prefs.setAboutMe(settings.aboutMe)
        prefs.setGeneralProfile(settings.generalProfile)
        prefs.replaceAwayNotes(settings.awayNotes)
        prefs.setReminders(settings.reminders)
        Edition.channels.forEach {
            // A backup that doesn't know a platform that needs care must not switch it on.
            prefs.setChannel(it, if (it.needsCare) it.name in settings.channelsOn else it.name !in settings.channelsOff)
        }
        people
    }

    private suspend fun insert(content: ByteArray) {
        val chats = mutableSetOf<Long>()
        val messages = mutableListOf<StoredMessage>()
        suspend fun flush() { db.messages().insert(messages); messages.clear() }
        content.lines { line ->
            when (line) {
                is Line.Settings -> Unit
                is Line.OfContact -> db.contacts().insert(line.it)
                // The other edition may have had a platform that this one doesn't.
                is Line.OfIdentity -> if (line.it.channel in Edition.channels) {
                    // Both numbers belong to the phone the backup was made on.
                    db.contacts().insert(line.it.copy(externalKey = MessageRepo.restoredKey(line.it.externalKey), smsThreadId = null))
                    chats += line.it.id
                }
                is Line.OfMessage -> if (line.it.identityId in chats) {
                    messages += if (line.it.source == Source.SMS) line.it.copy(externalId = null) else line.it
                    if (messages.size >= PAGE) flush()
                }
                is Line.OfDraft -> if (line.it.identityId in chats) db.drafts().insert(line.it)
                is Line.OfAutoReply -> if (line.it.identityId in chats) db.autoReplies().insert(line.it)
                is Line.OfPromise -> if (line.it.identityId in chats) db.reminders().insert(line.it)
            }
        }
        flush()
    }

    private inline fun ByteArray.lines(each: (Line) -> Unit) = GZIPInputStream(inputStream()).bufferedReader().use { reader ->
        while (true) each(json.decodeFromString(Line.serializer(), reader.readLine() ?: break))
    }

    private companion object {
        const val PAGE = 2_000
        const val NOT_COMPLETE = "This backup can't be read. It may come from a newer version of MyTwin."
    }
}
