package com.mytwin.ai

import com.mytwin.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Duration

/**
 * A bad draft the user reports to the makers of the app. The only thing MyTwin ever sends them, so
 * it holds exactly what the user saw and approved: never the chat or who it is with.
 */
data class DraftReport(val reason: String, val comment: String, /** Null unless the user included it. */ val draft: String?, val ai: String) {

    fun toJson(): String = buildJsonObject {
        put("reason", reason)
        put("comment", comment)
        put("draft", draft)
        put("ai", ai)
        put("version", BuildConfig.VERSION_NAME)
    }.toString()

    /** Returns false if it did not arrive. */
    suspend fun send(url: String = BuildConfig.REPORT_URL): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(url).post(toJson().toRequestBody("application/json".toMediaType())).build()
            client.newCall(request).execute().use { it.isSuccessful }
        } catch (_: IOException) {
            false
        }
    }

    companion object {
        /** Without an address to send to, the button is left out. */
        val isAvailable = BuildConfig.REPORT_URL.isNotEmpty()

        private val client by lazy { OkHttpClient.Builder().callTimeout(Duration.ofSeconds(30)).build() }
    }
}
