package com.mytwin.ai

import android.util.Log
import com.mytwin.ai.AiException.Kind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.addJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Duration

/** OpenAI, Gemini, DeepSeek, Grok and self-hosted servers such as Ollama, which share the chat completions format. */
class OpenAiCompatibleProvider(
    private val label: String,
    private val baseUrl: String,
    private val apiKey: String?,
    private val model: String,
    private val takesSchema: Boolean = true,
    private val effort: String? = null,
) : AiProvider {

    override suspend fun completeJson(request: AiRequest): String {
        val body = buildJsonObject {
            put("model", model)
            effort?.let { put("reasoning_effort", it) }
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    // Needed where the schema can't be enforced, and small local models follow it better too.
                    put("content", "${request.system}\n\nAnswer only with JSON matching this schema:\n${request.schema}")
                }
                addJsonObject { put("role", "user"); put("content", request.user) }
            }
            putJsonObject("response_format") {
                put("type", if (takesSchema) "json_schema" else "json_object")
                if (takesSchema) putJsonObject("json_schema") {
                    put("name", "answer")
                    put("strict", true)
                    put("schema", request.schema)
                }
            }
        }
        val http = Request.Builder().url("$baseUrl/chat/completions")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .apply { apiKey?.let { header("Authorization", "Bearer $it") } }
            .build()

        val (status, text) = try {
            call(http)
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            // Network details only: never the request or the answer.
            Log.w("MyTwin", "$label request failed: ${e.javaClass.simpleName}: ${e.message}")
            throw AiException(Kind.OFFLINE, "Couldn't reach $label. Check your connection.", e)
        }
        if (status !in 200..299) throw errorFor(status, text)
        return readAnswer(text)
    }

    /** Phones often lose a connection halfway, so a dropped one is tried once more. Timeouts are not. */
    private suspend fun call(http: Request): Pair<Int, String> {
        suspend fun once() = runInterruptible(Dispatchers.IO) {
            client.newCall(http).execute().use { it.code to it.body?.string().orEmpty() }
        }
        return try {
            once()
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            if (e is InterruptedIOException) throw e
            once()
        }
    }

    private fun errorFor(status: Int, text: String) = when {
        // Grok and Gemini answer a wrong key with 400, which can also mean a wrong setting.
        status == 401 || status == 403 || (status == 400 && text.contains("API key", ignoreCase = true)) ->
            AiException(Kind.BAD_KEY, "$label rejected the API key.")
        else -> errorFor(status)
    }

    private fun errorFor(status: Int) = when (status) {
        402 -> AiException(Kind.NO_CREDIT, "Your $label account is out of credit.")
        404 -> AiException(Kind.OTHER, "$label has no model called \"$model\", or the address is wrong.")
        429 -> AiException(Kind.RATE_LIMITED, "$label's limit was reached, or the account has no credit.")
        else -> AiException(Kind.OTHER, "$label returned an error (HTTP $status).")
    }

    private fun readAnswer(text: String): String {
        val choice = try {
            ((Json.parseToJsonElement(text) as? JsonObject)?.get("choices") as? JsonArray)?.firstOrNull() as? JsonObject
        } catch (_: SerializationException) {
            null
        } ?: throw AiException(Kind.OTHER, "$label sent an answer MyTwin can't read.")
        val message = choice["message"] as? JsonObject
        if ((message?.get("refusal") as? JsonPrimitive)?.contentOrNull != null ||
            (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull == "content_filter"
        ) {
            throw AiException(Kind.REFUSED, "$label declined to draft this reply.")
        }
        val content = (message?.get("content") as? JsonPrimitive)?.contentOrNull?.trim()
        if (content.isNullOrEmpty()) throw AiException(Kind.BAD_OUTPUT, "$label returned no text.")
        // Some servers ignore the format setting and wrap the JSON in a code block.
        return content.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    }

    private companion object {
        val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .callTimeout(Duration.ofMinutes(3))
                .readTimeout(Duration.ofMinutes(3))
                // A redirect could forward chats to a host the user never entered.
                .followRedirects(false)
                .build()
        }
    }
}
