package com.mytwin.ai

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaJsonOutputFormat
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import com.mytwin.ai.AiException.Kind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Duration

/** Claude through Anthropic's official SDK. [baseUrl] is only set by tests. */
class ClaudeProvider(apiKey: String, private val model: String, baseUrl: String? = null) : AiProvider {

    private val client = AnthropicOkHttpClient.builder()
        .apiKey(apiKey)
        .timeout(Duration.ofMinutes(2))
        .apply { baseUrl?.let { baseUrl(it) } }
        .build()

    override suspend fun completeJson(request: AiRequest): String {
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(16_000L)
            .system(request.system)
            .addUserMessage(request.user)
            .outputConfig(
                BetaOutputConfig.builder()
                    .effort(BetaOutputConfig.Effort.MEDIUM)
                    .format(BetaJsonOutputFormat.builder().schema(request.schema.toSdkSchema()).build())
                    .build(),
            )
            // If safety checks wrongly decline a message, Anthropic retries on another Claude model.
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .fallbacksDefault()
            .build()

        val response = try {
            runInterruptible(Dispatchers.IO) { client.beta().messages().create(params) }
        } catch (e: AnthropicException) {
            // A cancelled request also surfaces as a network error.
            currentCoroutineContext().ensureActive()
            throw e.toAiException()
        }
        return response.jsonText()
    }

    private fun BetaMessage.jsonText(): String {
        when (val stop = stopReason().orElse(null)) {
            BetaStopReason.END_TURN -> Unit
            BetaStopReason.REFUSAL -> throw AiException(Kind.REFUSED, "Claude declined to draft this reply.")
            BetaStopReason.SCHEMA_ENFORCEMENT_FAILED, BetaStopReason.MAX_TOKENS ->
                throw AiException(Kind.BAD_OUTPUT, "Claude's answer was incomplete.")
            else -> throw AiException(Kind.OTHER, "Claude stopped early ($stop).")
        }
        // Earlier text blocks can hold commentary; the last one holds the JSON.
        return content().mapNotNull { it.text().orElse(null)?.text() }.lastOrNull()
            ?: throw AiException(Kind.BAD_OUTPUT, "Claude returned no text.")
    }

    private fun AnthropicException.toAiException(): AiException = when (this) {
        is UnauthorizedException -> AiException(Kind.BAD_KEY, "Claude rejected the API key.", this)
        is PermissionDeniedException -> AiException(Kind.BAD_KEY, "This API key can't use the model \"$model\".", this)
        is RateLimitException -> AiException(Kind.RATE_LIMITED, "Claude's rate limit was reached. Try again shortly.", this)
        is AnthropicServiceException -> when (statusCode()) {
            402 -> AiException(Kind.NO_CREDIT, "Your Anthropic account is out of credit.", this)
            404 -> AiException(Kind.OTHER, "Claude has no model called \"$model\".", this)
            else -> AiException(Kind.OTHER, "Claude returned an error (HTTP ${statusCode()}).", this)
        }
        is AnthropicIoException -> AiException(Kind.OFFLINE, "Couldn't reach Claude. Check your connection.", this)
        else -> AiException(Kind.OTHER, "The Claude request failed.", this)
    }

    private fun JsonObject.toSdkSchema(): BetaJsonOutputFormat.Schema =
        BetaJsonOutputFormat.Schema.builder()
            .putAllAdditionalProperties(mapValues { JsonValue.from(it.value.toPlain()) })
            .build()

    private fun JsonElement.toPlain(): Any? = when (this) {
        is JsonNull -> null
        is JsonObject -> mapValues { it.value.toPlain() }
        is JsonArray -> map { it.toPlain() }
        is JsonPrimitive -> if (isString) content else booleanOrNull ?: longOrNull ?: doubleOrNull ?: content
    }

    companion object {
        const val DEFAULT_MODEL = "claude-opus-5-6"
    }
}
