package com.mytwin.ai

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.ZonedDateTime

/** A prompt plus the JSON shape the answer must have. The same for every provider. */
data class AiRequest(val system: String, val user: String, val schema: JsonObject)

interface AiProvider {
    /** Returns the raw JSON answer. Throws [AiException], and never tries another provider. */
    suspend fun completeJson(request: AiRequest): String
}

class AiException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind { NOT_SET_UP, BAD_KEY, RATE_LIMITED, NO_CREDIT, OFFLINE, REFUSED, BAD_OUTPUT, OTHER }
}

@Serializable
data class DraftReply(
    val intent: String,
    val urgency: String,
    val draft: String,
    val alternatives: List<String>,
    val missingInfo: List<String>,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        val schema: JsonObject = json.parseToJsonElement(
            """
            {
              "type": "object",
              "additionalProperties": false,
              "required": ["intent", "urgency", "draft", "alternatives", "missingInfo"],
              "properties": {
                "intent": {"type": "string", "description": "What the sender wants, in a few words"},
                "urgency": {"type": "string", "enum": ["low", "normal", "high"]},
                "draft": {"type": "string", "description": "The best reply, ready to send"},
                "alternatives": {"type": "array", "items": {"type": "string"},
                  "description": "Exactly two other replies that differ in approach"},
                "missingInfo": {"type": "array", "items": {"type": "string"},
                  "description": "Facts only the phone's owner knows and must fill in. Empty if none"}
              }
            }
            """,
        ) as JsonObject

        fun parse(raw: String): DraftReply {
            val reply = try {
                json.decodeFromString(serializer(), raw)
            } catch (e: SerializationException) {
                // The exception text can quote the draft, so it is not kept as the cause.
                throw AiException(AiException.Kind.BAD_OUTPUT, "The AI's answer was not in the expected format.")
            }
            if (reply.draft.isBlank()) {
                throw AiException(AiException.Kind.BAD_OUTPUT, "The AI returned an empty draft.")
            }
            return reply
        }
    }
}

/** Asks once more if the answer is malformed. */
private suspend fun <T> AiProvider.ask(request: AiRequest, parse: (String) -> T): T = try {
    parse(completeJson(request))
} catch (e: AiException) {
    if (e.kind != AiException.Kind.BAD_OUTPUT) throw e
    parse(completeJson(request))
}

/** Emails and long numbers in [context] are hidden from the AI, and are back in the answer. */
suspend fun AiProvider.draftReply(context: DraftContext): DraftReply {
    val mask = ContactMask()
    val reply = draftReply(PromptBuilder.DRAFT_SYSTEM, PromptBuilder.draftUser(context, mask))
    val draft = mask.restore(reply.draft)
    val alternatives = reply.alternatives.map(mask::restore)
    val missing = reply.missingInfo.map(mask::restore)
    // The AI made up or changed a placeholder. Listed as missing, it can't be sent by accident.
    val isLeft = missing.isEmpty() && (alternatives + draft).any(ContactMask::hasPlaceholder)
    return reply.copy(
        intent = mask.restore(reply.intent), draft = draft, alternatives = alternatives,
        missingInfo = if (isLeft) listOf("the detail in square brackets") else missing,
    )
}

/** Sends [user] as it is, so anything but a test should use the one above. */
suspend fun AiProvider.draftReply(system: String, user: String): DraftReply =
    ask(AiRequest(system, user, DraftReply.schema), DraftReply::parse)

suspend fun AiProvider.buildStyleProfile(messages: List<ReplyExample>): String =
    ask(AiRequest(PromptBuilder.PROFILE_SYSTEM, PromptBuilder.profileUser(messages), PromptBuilder.profileSchema)) { raw ->
        val profile = runCatching {
            Json.parseToJsonElement(raw).jsonObject["profile"]?.jsonPrimitive?.contentOrNull?.trim()
        }.getOrNull()
        if (profile.isNullOrEmpty()) {
            throw AiException(AiException.Kind.BAD_OUTPUT, "The AI didn't return a usable style profile.")
        }
        // It is used again in other requests, where "[number 1]" would be someone else's.
        ContactMask.withoutCounters(profile)
    }

/** What the user promised in a message, in a few words, or empty. [remindAt] is a local time, or empty. */
@Serializable
data class FoundPromise(val promise: String, val remindAt: String)

suspend fun AiProvider.findPromise(contactName: String, answered: List<String>, sent: String, now: ZonedDateTime): FoundPromise {
    val mask = ContactMask()
    val user = PromptBuilder.promiseUser(contactName, answered, sent, now, mask)
    return ask(AiRequest(PromptBuilder.PROMISE_SYSTEM, user, PromptBuilder.promiseSchema)) { raw ->
        try {
            Json { ignoreUnknownKeys = true }.decodeFromString(FoundPromise.serializer(), raw).let { it.copy(promise = mask.restore(it.promise)) }
        } catch (_: SerializationException) {
            // The exception text can quote the message, so it is not kept as the cause.
            throw AiException(AiException.Kind.BAD_OUTPUT, "The AI's answer was not in the expected format.")
        }
    }
}

/** Checks key, model and answer format with a made-up message. */
suspend fun AiProvider.testConnection(): DraftReply = draftReply(
    DraftContext(
        contactName = "Sam", channel = "SMS",
        styleProfile = "Short, casual, friendly messages. Rarely uses emoji.", profileIsGeneral = false,
        examples = emptyList(), edits = emptyList(), recent = emptyList(),
        incoming = listOf("Hey! Are we still on for Friday? What time?"),
        now = System.currentTimeMillis(), zone = java.time.ZoneId.systemDefault(),
    ),
)
