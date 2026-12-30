package com.mytwin.draft

import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.data.AppDatabase
import com.mytwin.data.EndedAway
import com.mytwin.data.Identity
import com.mytwin.data.MessageRepo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** UNSURE: the user may have answered in the chat app, where MyTwin could not see it. */
enum class Answered { YES, NO, UNSURE }

/** Whether the user has answered what came in at [messageAt], and whether MyTwin can know that at all. */
suspend fun MessageRepo.answered(identity: Identity, messageAt: Long): Answered {
    if (isAnswered(identity.id)) return Answered.YES
    val seenBothSides = (identity.twoSidedAt ?: 0) >= maxOf(messageAt, (CaptureStore.openedAt(identity.externalKey) ?: 0) - SCREEN_SLACK_MS)
    return if (identity.smsThreadId != null || seenBothSides || CaptureStore.isWaiting(identity.externalKey)) Answered.NO else Answered.UNSURE
}

/** Reading the chat and losing its notification happen at about the same time, in either order. */
const val SCREEN_SLACK_MS = 5_000L

/** Someone who wrote while the user was away. */
data class RecapPerson(
    val identityId: Long,
    val name: String,
    val channel: Channel,
    val lastText: String,
    val lastAt: Long,
    /** What went out by itself, oldest first. */
    val sentForYou: List<String>,
    val answered: Answered,
    /** The draft still waiting for the user, if any. */
    val draftId: Long?,
)

/** Who wrote during an absence, and who still needs an answer. */
class AwayRecap(private val db: AppDatabase, private val repo: MessageRepo) {

    /** Follows what the user does about it. */
    fun watch(ended: EndedAway): Flow<List<RecapPerson>> =
        db.invalidationTracker.createFlow("Contact", "Identity", "StoredMessage", "Draft", "AutoReply").map { load(ended) }

    /** Those who still need an answer come first, then the newest. */
    suspend fun load(ended: EndedAway): List<RecapPerson> =
        db.messages().receivedBetween(ended.from, ended.endedAt).groupBy { it.identityId }.mapNotNull { (identityId, messages) ->
            val identity = db.contacts().identity(identityId) ?: return@mapNotNull null
            val contact = db.contacts().contact(identity.contactId) ?: return@mapNotNull null
            RecapPerson(
                identityId, contact.name, identity.channel, messages.first().text, messages.first().timestamp,
                sentForYou = db.autoReplies().sentBetween(identityId, ended.from, ended.endedAt).map { it.text },
                answered = repo.answered(identity, messages.first().timestamp),
                draftId = db.drafts().open(identityId).firstOrNull()?.id,
            )
        }.sortedWith(compareBy<RecapPerson> { listOf(Answered.NO, Answered.UNSURE, Answered.YES).indexOf(it.answered) }.thenByDescending { it.lastAt })
}

/** "Asha", "Asha and Ben", "Asha, Ben and 2 others". */
fun joinNames(names: List<String>): String = when {
    names.size <= 2 -> names.joinToString(" and ")
    names.size == 3 -> "${names[0]}, ${names[1]} and ${names[2]}"
    else -> "${names[0]}, ${names[1]} and ${names.size - 2} others"
}
