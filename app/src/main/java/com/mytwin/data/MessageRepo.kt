package com.mytwin.data

import androidx.room.withTransaction
import com.mytwin.capture.Channel
import com.mytwin.capture.IncomingChat
import com.mytwin.capture.SensitiveFilter
import com.mytwin.history.ImportedChat
import com.mytwin.history.MergeItem
import com.mytwin.history.MessageMerger
import com.mytwin.history.SmsHistory
import com.mytwin.screen.ScreenChat

/** Decides which person a message belongs to, and stores it only if that person is switched on. */
class MessageRepo(
    private val db: AppDatabase,
    /** Null in the edition that has no SMS. */
    private val sms: SmsHistory?,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val contacts = db.contacts()
    private val messages = db.messages()

    /**
     * Remembers who wrote. Returns the chat's identity if the contact is switched on, else null,
     * in which case only the name was stored.
     */
    suspend fun recordIncoming(chat: IncomingChat): Identity? = db.withTransaction {
        val identity = resolve(chat)
        contacts.seen(identity.contactId, clock())
        if (contacts.contact(identity.contactId)?.enabled != true) return@withTransaction null
        // The phone's SMS store already has both sides, with exact times.
        if (identity.smsThreadId == null) {
            val new = chat.messages.filter {
                // Chat apps repeat our own inline replies back to us in the notification.
                !it.fromMe || messages.ownDuplicates(identity.id, it.text, it.timestamp - REPEAT_MS) == 0
            }
            messages.insert(
                new.map {
                    StoredMessage(
                        identityId = identity.id, text = it.text, fromMe = it.fromMe, timestamp = it.timestamp,
                        source = Source.NOTIFICATION, externalId = "ntf:${it.timestamp}:${it.fromMe}:${it.text.hashCode()}",
                    )
                },
            )
        }
        identity
    }

    private suspend fun resolve(chat: IncomingChat): Identity {
        val newest = chat.messages.last()
        val thread = if (chat.channel == Channel.SMS) sms?.findThread(newest.text, newest.timestamp) else null
        val byKey = contacts.byKey(chat.channel, chat.key)

        if (thread != null) {
            contacts.bySmsThread(thread)?.let { return it }
            if (byKey != null && byKey.smsThreadId == null) {
                return byKey.copy(smsThreadId = thread).also { contacts.update(it) }
            }
            if (byKey == null) restored(chat)?.let { r -> return r.copy(externalKey = chat.key, smsThreadId = thread).also { contacts.update(it) } }
            // Same name and notification id, but another number: a different person.
            return create(chat, if (byKey == null) chat.key else "${chat.key}#$thread", thread)
        }
        if (byKey != null) return byKey

        // An imported chat waits under its name until the first real notification arrives.
        val imported = contacts.byName(chat.channel, chat.contactName).filter { it.externalKey.startsWith(IMPORT_KEY) }
        return (restored(chat) ?: imported.singleOrNull())?.copy(externalKey = chat.key)?.also { contacts.update(it) }
            ?: create(chat, chat.key, null)
    }

    /** A chat from a backup, waiting for its first notification on this phone. Its key may be another one here, so its name counts too. */
    private suspend fun restored(chat: IncomingChat): Identity? = contacts.byKey(chat.channel, RESTORED_KEY + chat.key)
        ?: contacts.byName(chat.channel, chat.contactName).singleOrNull()?.takeIf { it.externalKey.startsWith(RESTORED_KEY) }

    private suspend fun create(chat: IncomingChat, key: String, thread: Long?): Identity {
        val contactId = contacts.insert(Contact(name = chat.contactName))
        val identity = Identity(
            contactId = contactId, channel = chat.channel, externalKey = key,
            displayName = chat.contactName, smsThreadId = thread,
        )
        return identity.copy(id = contacts.insert(identity))
    }

    /** Copies any SMS we don't have yet, both sides. */
    suspend fun syncSms(identity: Identity) {
        val thread = identity.smsThreadId ?: return
        val rows = sms?.read(thread).orEmpty().filterNot { SensitiveFilter.looksLikeOneTimeCode(it.text) }
        val restored = messages.restoredSms(identity.id)
        if (restored.isNotEmpty()) {
            // The same messages, under this phone's numbers. Each one is claimed once.
            val waiting = restored.groupByTo(mutableMapOf()) { Triple(it.timestamp, it.fromMe, it.text) }
            messages.update(rows.mapNotNull { row -> waiting[Triple(row.timestamp, row.fromMe, row.text)]?.removeFirstOrNull()?.copy(externalId = "sms:${row.id}") })
        }
        messages.insert(
            rows.map {
                StoredMessage(
                    identityId = identity.id, text = it.text, fromMe = it.fromMe, timestamp = it.timestamp,
                    source = Source.SMS, externalId = "sms:${it.id}",
                )
            },
        )
        if (rows.isNotEmpty()) contacts.seenBothSides(identity.id, clock())
    }

    /**
     * Stores what a chat screen showed. Returns the identity, or null if nothing may be stored:
     * a group, an unknown name, a switched-off contact, or two contacts with the same name.
     */
    suspend fun ingestScreen(chat: ScreenChat): Identity? = db.withTransaction {
        if (chat.isGroup || chat.messages.isEmpty()) return@withTransaction null
        val identity = contacts.byName(chat.channel, chat.contactName).singleOrNull() ?: return@withTransaction null
        if (contacts.contact(identity.contactId)?.enabled != true) return@withTransaction null

        val incoming = chat.messages.filterNot { SensitiveFilter.looksLikeOneTimeCode(it.text) }
            .map { MergeItem(it.text, it.fromMe) }
        insertMerged(identity.id, incoming) { item ->
            StoredMessage(
                identityId = identity.id, text = item.text, fromMe = item.fromMe,
                timestamp = item.timestamp!!, source = Source.SCREEN,
            )
        }
        contacts.seenBothSides(identity.id, clock())
        identity
    }

    private suspend fun insertMerged(identityId: Long, incoming: List<MergeItem>, build: (MergeItem) -> StoredMessage) {
        val existing = messages.newest(identityId, MERGE_WINDOW).asReversed().map { MergeItem(it.text, it.fromMe, it.timestamp) }
        messages.insert(MessageMerger.newMessages(existing, incoming, clock()).map(build))
    }

    /** Whether the user has already answered, going by the newest stored message. An automatic "I'm away" is not an answer. */
    suspend fun isAnswered(identityId: Long): Boolean {
        val notices = db.autoReplies().notices(identityId)
        return messages.newest(identityId, CHAIN).firstOrNull { !it.fromMe || !notices.include(it) }?.fromMe == true
    }

    /**
     * What came before [incoming] and is still unanswered because only an automatic "I'm away" went out.
     * Chat apps may drop those messages from the notification once we reply. Oldest first, with [incoming] last.
     */
    suspend fun withUnanswered(identityId: Long, incoming: List<String>): List<String> {
        val notices = db.autoReplies().notices(identityId).ifEmpty { return incoming }
        val chain = messages.newest(identityId, CHAIN).takeWhile { !it.fromMe || notices.include(it) }
        val told = chain.lastOrNull { it.fromMe }?.timestamp ?: return incoming
        val waiting = chain.filter { !it.fromMe && it.timestamp >= told - REPEAT_MS }.asReversed().map { it.text }
        // The notification may hold more than was stored, so it still decides what is newest.
        return (waiting + incoming).asReversed().distinct().asReversed()
    }

    /** The phone's own SMS store and the screen give no id, so go by text and time. */
    private fun List<AutoReply>.include(m: StoredMessage) =
        any { it.text == m.text && kotlin.math.abs(it.sentAt - m.timestamp) < REPEAT_MS }

    /** [automatic]: the user has not seen the chat, so their side of it may still be unknown. */
    suspend fun recordSent(identityId: Long, text: String, automatic: Boolean = false) {
        val identity = contacts.identity(identityId) ?: return
        if (identity.smsThreadId == null) {
            messages.insert(
                listOf(StoredMessage(identityId = identityId, text = text, fromMe = true, timestamp = clock(), source = Source.SENT)),
            )
        }
        if (!automatic) contacts.seenBothSides(identityId, clock())
    }

    /**
     * Stores an export file. [ownerName] is the user's own name in it. Goes to [contactId] if
     * given, otherwise to the contact with that chat's name, creating one (switched off) if needed.
     * Importing again only adds what is new. Returns the contact id.
     */
    suspend fun importChat(chat: ImportedChat, ownerName: String, contactId: Long? = null): Long = db.withTransaction {
        require(!chat.isGroup) { "Group chats are not supported" }
        val identity = when {
            contactId != null -> contacts.identitiesOf(contactId).firstOrNull { it.channel == chat.channel }
            else -> contacts.byName(chat.channel, chat.title).singleOrNull()
        } ?: run {
            val owner = contactId ?: contacts.insert(Contact(name = chat.title, lastSeenAt = chat.lines.last().timestamp))
            val new = Identity(
                contactId = owner, channel = chat.channel,
                externalKey = "$IMPORT_KEY${chat.channel}:${chat.title}:$owner", displayName = chat.title,
            )
            new.copy(id = contacts.insert(new))
        }

        val seen = mutableMapOf<String, Int>()
        val rows = chat.lines.filterNot { SensitiveFilter.looksLikeOneTimeCode(it.text) }.map {
            val fromMe = it.sender == ownerName
            val base = "imp:${it.timestamp}:$fromMe:${it.text.hashCode()}"
            // Two identical messages in the same minute are still two messages.
            val nth = seen.merge(base, 1, Int::plus)
            StoredMessage(
                identityId = identity.id, text = it.text, fromMe = fromMe, timestamp = it.timestamp,
                source = Source.IMPORT, externalId = "$base:$nth",
            )
        }
        // The export has exact times, so it replaces what we pieced together from notifications
        // and the screen. Only messages the export doesn't have are put back.
        val pieced = messages.notImported(identity.id)
        messages.deleteNotImported(identity.id)
        messages.insert(rows)
        insertMerged(identity.id, pieced.mapIndexed { i, m -> MergeItem(m.text, m.fromMe, m.timestamp, tag = i) }) { item ->
            pieced[item.tag].copy(id = 0, timestamp = item.timestamp!!)
        }
        chat.lines.lastOrNull()?.let { contacts.seenBothSides(identity.id, it.timestamp) }
        identity.contactId
    }

    /** Joins [otherId] into [keepId]: same person on another platform. */
    suspend fun link(keepId: Long, otherId: Long) = db.withTransaction {
        if (keepId == otherId) return@withTransaction
        val keep = contacts.contact(keepId) ?: return@withTransaction
        val other = contacts.contact(otherId) ?: return@withTransaction
        contacts.identitiesOf(otherId).forEach { contacts.update(it.copy(contactId = keepId)) }
        contacts.deleteContact(otherId)
        contacts.setNotes(keepId, listOfNotNull(keep.notes, other.notes).joinToString("\n").ifEmpty { null })
        contacts.setTone(keepId, keep.tone ?: other.tone)
        // The old profile was built from fewer messages; rebuild unless the user wrote it.
        if (!keep.profileEdited) contacts.setProfile(keepId, null, false, 0)
    }

    /** Splits one platform off again. The new contact starts switched off. */
    suspend fun unlink(identityId: Long) = db.withTransaction {
        val identity = contacts.identity(identityId) ?: return@withTransaction
        if (contacts.identitiesOf(identity.contactId).size < 2) return@withTransaction
        val contact = contacts.contact(identity.contactId) ?: return@withTransaction
        val newId = contacts.insert(Contact(name = identity.displayName, lastSeenAt = contact.lastSeenAt))
        contacts.update(identity.copy(contactId = newId))
        if (!contact.profileEdited) contacts.setProfile(contact.id, null, false, 0)
    }

    companion object {
        private const val IMPORT_KEY = "import:"
        private const val RESTORED_KEY = "restored:"
        private const val MERGE_WINDOW = 400
        /** How far back unanswered messages are looked for. */
        private const val CHAIN = 20
        private const val REPEAT_MS = 10 * 60 * 1000L

        /** The key a chat gets when it comes from a backup. Imported chats wait for their first notification already. */
        fun restoredKey(key: String) = if (key.startsWith(IMPORT_KEY) || key.startsWith(RESTORED_KEY)) key else RESTORED_KEY + key
    }
}
