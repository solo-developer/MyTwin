package com.mytwin.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mytwin.ai.Tone
import com.mytwin.capture.Channel
import kotlinx.serialization.Serializable

/** A person. Off until the user switches them on: until then no message text is stored or sent. */
@Serializable
@Entity
data class Contact(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val enabled: Boolean = false,
    val styleProfile: String? = null,
    /** The user edited the profile, so it must not be rebuilt automatically. */
    val profileEdited: Boolean = false,
    /** How many of the user's own messages the profile was built from. */
    val profileMessageCount: Int = 0,
    /** Facts the user wrote down about this person, for the AI to use in drafts. */
    val notes: String? = null,
    /** How every draft to this person should sound. Null: the way the user usually writes to them. */
    val tone: Tone? = null,
    val lastSeenAt: Long = 0,
)

/** One chat with a [Contact] on one platform. A contact can have several. */
@Serializable
@Entity(
    indices = [Index("channel", "externalKey", unique = true), Index("contactId"), Index("smsThreadId")],
    foreignKeys = [ForeignKey(Contact::class, ["id"], ["contactId"], onDelete = ForeignKey.CASCADE)],
)
data class Identity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val contactId: Long,
    val channel: Channel,
    /** The notification chat key, or an import key until the first notification arrives. */
    val externalKey: String,
    val displayName: String,
    val smsThreadId: Long? = null,
    /** When we last saw both sides of this chat, not just their messages. */
    val twoSidedAt: Long? = null,
)

enum class Source { NOTIFICATION, SMS, IMPORT, SCREEN, SENT }

@Serializable
@Entity(
    indices = [Index("identityId", "timestamp"), Index("identityId", "externalId", unique = true)],
    foreignKeys = [ForeignKey(Identity::class, ["id"], ["identityId"], onDelete = ForeignKey.CASCADE)],
)
data class StoredMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identityId: Long,
    val text: String,
    val fromMe: Boolean,
    val timestamp: Long,
    val source: Source,
    /** Identifies the same message when it is read again. Null when the source has no stable id. */
    val externalId: String? = null,
)

/** SCHEDULED: the user approved [Draft.finalText] to go out at [Draft.sendAt]. */
enum class DraftStatus { READY, FAILED, SCHEDULED, SENT, DISMISSED }

@Serializable
@Entity(
    indices = [Index("identityId"), Index("chatKey", "incomingAt")],
    foreignKeys = [ForeignKey(Identity::class, ["id"], ["identityId"], onDelete = ForeignKey.CASCADE)],
)
data class Draft(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identityId: Long,
    val chatKey: String,
    val packageName: String,
    /** The unanswered messages, oldest first. */
    val incoming: List<String>,
    /** When the newest of them came that needs an answer, so not a photo. */
    val incomingAt: Long,
    val intent: String = "",
    val urgency: String = "normal",
    val text: String = "",
    val alternatives: List<String> = emptyList(),
    val missingInfo: List<String> = emptyList(),
    /** Too little history with this person to match their tone well. */
    val lowConfidence: Boolean = false,
    /** The user's own side of the chat has not been seen recently. */
    val contextStale: Boolean = false,
    val status: DraftStatus = DraftStatus.READY,
    val error: String? = null,
    /** What the user approved: sent, scheduled, or held back after being scheduled. */
    val finalText: String? = null,
    val createdAt: Long,
    val sendAt: Long? = null,
    /** The newest message in the chat when the user scheduled the reply. A later one holds it back. */
    val newestAt: Long? = null,
    /** The [Away.since] of the away note that was on when this was written. What it says may stop being true with the note. */
    val awaySince: Long? = null,
) {
    /** The text to show and send. */
    val reply: String get() = finalText ?: text

    /** The user has to fill something in before this can be sent. */
    val needsInput: Boolean get() = missingInfo.isNotEmpty() && (finalText == null || hasGap(finalText))

    /** Gaps look like [time]. Sending one by accident would be embarrassing. */
    fun hasGap(reply: String) = missingInfo.isNotEmpty() && GAP.containsMatchIn(reply)

    /** Whether this must not go out unread: something is missing, it is urgent, or it may not sound like the user. */
    val needsChecking: Boolean get() =
        status != DraftStatus.READY || missingInfo.isNotEmpty() || text.isBlank() || GAP.containsMatchIn(text) || urgency == "high" || lowConfidence

    private companion object {
        val GAP = Regex("""\[[^\]]+]""")
    }
}

/** A message that went out by itself while an away note was on. */
@Serializable
@Entity(
    indices = [Index("identityId")],
    foreignKeys = [ForeignKey(Identity::class, ["id"], ["identityId"], onDelete = ForeignKey.CASCADE)],
)
data class AutoReply(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identityId: Long,
    val text: String,
    val sentAt: Long,
    /** False for the user's own "I'm away" text: it answers nothing, so their message still waits for a reply. */
    val isAnswer: Boolean,
)

/** Something to tell the user at [dueAt]: a message without an answer, or a promise they made. Never sends anything. */
@Serializable
@Entity(
    indices = [Index("identityId"), Index("draftId")],
    foreignKeys = [ForeignKey(Identity::class, ["id"], ["identityId"], onDelete = ForeignKey.CASCADE)],
)
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identityId: Long,
    /** The draft that waits for the user. Null for a promise. */
    val draftId: Long? = null,
    /** What the user promised. Empty for a draft. */
    val text: String = "",
    val dueAt: Long,
    /** A promise stays listed after its reminder, until the user says it is done. */
    val shownAt: Long? = null,
)
