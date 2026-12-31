package com.mytwin.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import com.mytwin.ai.Tone
import com.mytwin.capture.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

class Converters {
    @TypeConverter fun toJson(value: List<String>): String = Json.encodeToString(value)
    @TypeConverter fun fromJson(value: String): List<String> = Json.decodeFromString(value)
}

/** A message with the platform it came from. */
data class ChatLine(@Embedded val message: StoredMessage, val channel: Channel)

data class DraftWithName(
    @Embedded val draft: Draft,
    @ColumnInfo(name = "contactName") val contactName: String,
    @ColumnInfo(name = "contactId") val contactId: Long,
    @ColumnInfo(name = "channel") val channel: Channel,
)

@Dao
interface ContactDao {
    /** Not sorted by who is switched on: a person must not move when their switch is tapped. */
    @Query("SELECT * FROM Contact ORDER BY lastSeenAt DESC, name") fun watchContacts(): Flow<List<Contact>>
    @Query("SELECT * FROM Contact WHERE id = :id") fun watchContact(id: Long): Flow<Contact?>
    @Query("SELECT * FROM Contact WHERE id = :id") suspend fun contact(id: Long): Contact?
    @Insert suspend fun insert(contact: Contact): Long
    @Update suspend fun update(contact: Contact)
    @Query("DELETE FROM Contact WHERE id = :id") suspend fun deleteContact(id: Long)
    @Query("UPDATE Contact SET lastSeenAt = :at WHERE id = :id") suspend fun seen(id: Long, at: Long)
    @Query("UPDATE Contact SET enabled = :on WHERE id = :id") suspend fun setEnabled(id: Long, on: Boolean)
    @Query("UPDATE Contact SET styleProfile = :profile, profileEdited = :edited, profileMessageCount = :count WHERE id = :id")
    suspend fun setProfile(id: Long, profile: String?, edited: Boolean, count: Int)

    @Query("UPDATE Contact SET notes = :notes WHERE id = :id") suspend fun setNotes(id: Long, notes: String?)
    @Query("UPDATE Contact SET tone = :tone WHERE id = :id") suspend fun setTone(id: Long, tone: Tone?)

    @Query("SELECT i.* FROM Identity i JOIN Contact c ON c.id = i.contactId WHERE c.enabled AND i.smsThreadId IS NOT NULL")
    suspend fun enabledSms(): List<Identity>
    @Query("SELECT * FROM Identity") fun watchIdentities(): Flow<List<Identity>>
    @Query("SELECT * FROM Identity WHERE id = :id") suspend fun identity(id: Long): Identity?
    @Query("SELECT * FROM Identity WHERE contactId = :contactId") suspend fun identitiesOf(contactId: Long): List<Identity>
    @Query("SELECT * FROM Identity WHERE channel = :channel AND externalKey = :key") suspend fun byKey(channel: Channel, key: String): Identity?
    @Query("SELECT * FROM Identity WHERE smsThreadId = :threadId") suspend fun bySmsThread(threadId: Long): Identity?
    @Query("SELECT * FROM Identity WHERE channel = :channel AND displayName = :name") suspend fun byName(channel: Channel, name: String): List<Identity>
    @Insert suspend fun insert(identity: Identity): Long
    @Update suspend fun update(identity: Identity)
    @Query("UPDATE Identity SET twoSidedAt = MAX(COALESCE(twoSidedAt, 0), :at) WHERE id = :id") suspend fun seenBothSides(id: Long, at: Long)
}

/** Leaves out what MyTwin sent by itself: the user never saw it, so it says nothing about how they write. */
private const val NOT_AUTOMATIC = "NOT (m.fromMe AND EXISTS (SELECT 1 FROM AutoReply a WHERE a.identityId = m.identityId AND a.text = m.text))"

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(messages: List<StoredMessage>): List<Long>

    /** Newest first. */
    @Query("SELECT * FROM StoredMessage WHERE identityId = :identityId ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun newest(identityId: Long, limit: Int): List<StoredMessage>

    /**
     * What people who are switched on wrote in that time, newest first. Leaves out what was only seen on
     * the screen: the user had the chat open, and its times are estimates.
     */
    @Query(
        "SELECT m.* FROM StoredMessage m JOIN Identity i ON i.id = m.identityId JOIN Contact c ON c.id = i.contactId " +
            "WHERE c.enabled AND NOT m.fromMe AND m.source != 'SCREEN' AND m.timestamp BETWEEN :from AND :to ORDER BY m.timestamp DESC, m.id DESC",
    )
    suspend fun receivedBetween(from: Long, to: Long): List<StoredMessage>

    /** Newest first, across every platform linked to the contact. */
    @Query(
        "SELECT m.*, i.channel AS channel FROM StoredMessage m JOIN Identity i ON i.id = m.identityId " +
            "WHERE i.contactId = :contactId ORDER BY m.timestamp DESC, m.id DESC LIMIT :limit",
    )
    suspend fun newestForContact(contactId: Long, limit: Int): List<ChatLine>

    /** Like [newestForContact], for learning how the user writes. */
    @Query(
        "SELECT m.*, i.channel AS channel FROM StoredMessage m JOIN Identity i ON i.id = m.identityId " +
            "WHERE i.contactId = :contactId AND $NOT_AUTOMATIC ORDER BY m.timestamp DESC, m.id DESC LIMIT :limit",
    )
    suspend fun writtenByHand(contactId: Long, limit: Int): List<ChatLine>

    @Query("SELECT COUNT(*) FROM StoredMessage m JOIN Identity i ON i.id = m.identityId WHERE i.contactId = :contactId AND m.fromMe AND $NOT_AUTOMATIC")
    suspend fun ownCount(contactId: Long): Int

    @Query("SELECT COUNT(*) FROM StoredMessage m JOIN Identity i ON i.id = m.identityId WHERE i.contactId = :contactId")
    fun watchCount(contactId: Long): Flow<Int>

    @Query("SELECT EXISTS(SELECT 1 FROM StoredMessage WHERE source = 'IMPORT')") fun watchAnyImported(): Flow<Boolean>

    /** The user's own messages, only to people who are switched on. */
    @Query(
        "SELECT m.text FROM StoredMessage m JOIN Identity i ON i.id = m.identityId JOIN Contact c ON c.id = i.contactId " +
            "WHERE m.fromMe AND c.enabled AND $NOT_AUTOMATIC ORDER BY m.timestamp DESC LIMIT :limit",
    )
    suspend fun ownTexts(limit: Int): List<String>

    /** How many messages [ownTexts] could choose from. */
    @Query(
        "SELECT COUNT(*) FROM StoredMessage m JOIN Identity i ON i.id = m.identityId JOIN Contact c ON c.id = i.contactId " +
            "WHERE m.fromMe AND c.enabled AND $NOT_AUTOMATIC",
    )
    suspend fun ownTotal(): Int

    @Query("SELECT * FROM StoredMessage WHERE identityId = :identityId AND source != 'IMPORT' ORDER BY timestamp, id")
    suspend fun notImported(identityId: Long): List<StoredMessage>
    @Query("DELETE FROM StoredMessage WHERE identityId = :identityId AND source != 'IMPORT'") suspend fun deleteNotImported(identityId: Long)

    /** SMS from a backup, not found on this phone so far. */
    @Query("SELECT * FROM StoredMessage WHERE identityId = :identityId AND source = 'SMS' AND externalId IS NULL") suspend fun restoredSms(identityId: Long): List<StoredMessage>
    @Update suspend fun update(messages: List<StoredMessage>)

    @Query("SELECT COUNT(*) FROM StoredMessage WHERE identityId = :identityId AND fromMe AND text = :text AND timestamp > :since")
    suspend fun ownDuplicates(identityId: Long, text: String, since: Long): Int
}

@Dao
interface DraftDao {
    @Query(
        "SELECT d.*, c.name AS contactName, c.id AS contactId, i.channel AS channel FROM Draft d " +
            "JOIN Identity i ON i.id = d.identityId JOIN Contact c ON c.id = i.contactId " +
            "WHERE d.status IN ('READY', 'FAILED', 'SCHEDULED') ORDER BY d.createdAt DESC",
    )
    fun watchOpen(): Flow<List<DraftWithName>>

    @Query(
        "SELECT d.*, c.name AS contactName, c.id AS contactId, i.channel AS channel FROM Draft d " +
            "JOIN Identity i ON i.id = d.identityId JOIN Contact c ON c.id = i.contactId WHERE d.id = :id",
    )
    fun watch(id: Long): Flow<DraftWithName?>

    @Query("SELECT * FROM Draft WHERE id = :id") suspend fun get(id: Long): Draft?
    @Insert suspend fun insert(draft: Draft): Long
    @Update suspend fun update(draft: Draft)
    @Query("SELECT COUNT(*) FROM Draft WHERE chatKey = :chatKey AND incomingAt = :incomingAt") suspend fun countFor(chatKey: String, incomingAt: Long): Int
    @Query("SELECT * FROM Draft WHERE identityId = :identityId AND status IN ('READY', 'FAILED', 'SCHEDULED') ORDER BY createdAt DESC")
    suspend fun open(identityId: Long): List<Draft>
    @Query("SELECT * FROM Draft WHERE status = 'SCHEDULED'") suspend fun scheduled(): List<Draft>
    @Query("UPDATE Draft SET status = 'DISMISSED' WHERE id IN (:ids) AND status IN ('READY', 'FAILED', 'SCHEDULED')") suspend fun dismiss(ids: List<Long>)

    /** Drafts the user changed before sending: the best examples of what the AI got wrong. */
    @Query(
        "SELECT d.* FROM Draft d JOIN Identity i ON i.id = d.identityId WHERE i.contactId = :contactId " +
            "AND d.status = 'SENT' AND d.finalText IS NOT NULL AND d.finalText != d.text ORDER BY d.createdAt DESC LIMIT :limit",
    )
    suspend fun edited(contactId: Long, limit: Int): List<Draft>
}

@Dao
interface AutoReplyDao {
    @Insert suspend fun insert(reply: AutoReply): Long
    @Query("DELETE FROM AutoReply WHERE id = :id") suspend fun delete(id: Long)

    /** Counted per person, not per chat: nobody needs to hear it again in another app. */
    @Query(
        "SELECT COUNT(*) FROM AutoReply a JOIN Identity i ON i.id = a.identityId " +
            "WHERE i.contactId = :contactId AND a.isAnswer = :isAnswer AND a.sentAt >= :since",
    )
    suspend fun count(contactId: Long, isAnswer: Boolean, since: Long): Int

    @Query("SELECT * FROM AutoReply WHERE identityId = :identityId AND NOT isAnswer") suspend fun notices(identityId: Long): List<AutoReply>
    @Query("SELECT * FROM AutoReply WHERE identityId = :identityId AND sentAt BETWEEN :from AND :to ORDER BY sentAt") suspend fun sentBetween(identityId: Long, from: Long, to: Long): List<AutoReply>
}

data class PromiseWithName(@Embedded val reminder: Reminder, @ColumnInfo(name = "contactName") val contactName: String)

@Dao
interface ReminderDao {
    @Insert suspend fun insert(reminder: Reminder): Long
    @Query("SELECT * FROM Reminder WHERE id = :id") suspend fun get(id: Long): Reminder?
    @Query("DELETE FROM Reminder WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE Reminder SET dueAt = :dueAt, shownAt = NULL WHERE id = :id") suspend fun postpone(id: Long, dueAt: Long)
    @Query("UPDATE Reminder SET shownAt = :at WHERE id = :id") suspend fun shown(id: Long, at: Long)

    /** Drafts that were sent or dismissed need no reminder any more. */
    @Query("DELETE FROM Reminder WHERE draftId IN (SELECT id FROM Draft WHERE status IN ('SENT', 'DISMISSED'))") suspend fun deleteSettled()
    @Query("SELECT * FROM Reminder WHERE shownAt IS NULL AND dueAt <= :now ORDER BY dueAt") suspend fun due(now: Long): List<Reminder>
    @Query("SELECT MIN(r.dueAt) FROM Reminder r LEFT JOIN Draft d ON d.id = r.draftId WHERE r.shownAt IS NULL AND (r.draftId IS NULL OR d.status NOT IN ('SENT', 'DISMISSED'))")
    fun watchNext(): Flow<Long?>

    @Query("SELECT * FROM Reminder WHERE identityId = :identityId AND draftId IS NULL") suspend fun promisesTo(identityId: Long): List<Reminder>
    @Query(
        "SELECT r.*, c.name AS contactName FROM Reminder r JOIN Identity i ON i.id = r.identityId " +
            "JOIN Contact c ON c.id = i.contactId WHERE r.draftId IS NULL ORDER BY r.dueAt",
    )
    fun watchPromises(): Flow<List<PromiseWithName>>
}

/** Whole tables, for [com.mytwin.backup.Backup]. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM Contact") suspend fun contacts(): List<Contact>
    @Query("SELECT * FROM Identity") suspend fun identities(): List<Identity>
    @Query("SELECT * FROM StoredMessage WHERE id > :after ORDER BY id LIMIT :limit") suspend fun messages(after: Long, limit: Int): List<StoredMessage>
    @Query("SELECT * FROM Draft WHERE status = 'SENT'") suspend fun sentDrafts(): List<Draft>
    @Query("SELECT * FROM AutoReply") suspend fun autoReplies(): List<AutoReply>
    @Query("SELECT * FROM Reminder WHERE draftId IS NULL") suspend fun promises(): List<Reminder>

    /** Takes everything else along: it all belongs to a contact. */
    @Query("DELETE FROM Contact") suspend fun deleteAll()
    @Query("DELETE FROM Contact WHERE id NOT IN (SELECT contactId FROM Identity)") suspend fun deleteContactsWithoutChats()
}

@Database(
    entities = [Contact::class, Identity::class, StoredMessage::class, Draft::class, AutoReply::class, Reminder::class],
    version = 6,
    // 2: Contact.notes. 3: Draft.sendAt and newestAt. 4: AutoReply, Draft.awaySince. 5: Reminder. 6: Contact.tone
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6),
    ],
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun contacts(): ContactDao
    abstract fun messages(): MessageDao
    abstract fun drafts(): DraftDao
    abstract fun autoReplies(): AutoReplyDao
    abstract fun reminders(): ReminderDao
    abstract fun backup(): BackupDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "mytwin.db").build()
    }
}
