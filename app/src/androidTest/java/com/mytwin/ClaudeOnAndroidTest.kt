package com.mytwin

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mytwin.ai.AiException
import com.mytwin.ai.AndroidKeyVault
import com.mytwin.ai.ClaudeProvider
import com.mytwin.ai.draftReply
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Proves the Claude SDK, built for desktop Java, works on Android. */
@RunWith(AndroidJUnit4::class)
class ClaudeOnAndroidTest {
    private val draft = """{"intent":"confirm plan","urgency":"normal","draft":"Yep! [time]?","alternatives":["a","b"],"missingInfo":["time"]}"""

    private fun answer(stop: String, text: String = draft) = MockResponse().setHeader("content-type", "application/json").setBody(
        JSONObject()
            .put("id", "msg_1").put("type", "message").put("role", "assistant").put("model", "claude-opus-5-6")
            .put("stop_reason", stop).put("stop_sequence", JSONObject.NULL)
            .put("content", org.json.JSONArray().put(JSONObject().put("type", "text").put("text", text)))
            .put("usage", JSONObject().put("input_tokens", 10).put("output_tokens", 5))
            .toString(),
    )

    private fun <T> withServer(vararg responses: MockResponse, block: (MockWebServer, ClaudeProvider) -> T): T =
        MockWebServer().use { server ->
            responses.forEach(server::enqueue)
            server.start()
            block(server, ClaudeProvider("test-key", "claude-opus-5-6", server.url("/").toString().trimEnd('/')))
        }

    @Test fun sendsExpectedRequestAndReadsDraft() = withServer(answer("end_turn")) { server, claude ->
        val reply = runBlocking { claude.draftReply("sys", "hello") }
        assertEquals("Yep! [time]?", reply.draft)
        assertEquals(listOf("time"), reply.missingInfo)

        val request = server.takeRequest()
        assertEquals("Bearer test-key", request.getHeader("Authorization"))
        assertTrue(request.headers.values("anthropic-beta").joinToString().contains("server-side-fallback-2026-07-01"))
        val body = JSONObject(request.body.readUtf8())
        assertEquals("claude-opus-5-6", body.getString("model"))
        assertEquals("default", body.getString("fallbacks"))
        assertEquals("medium", body.getJSONObject("output_config").getString("effort"))
        val format = body.getJSONObject("output_config").getJSONObject("format")
        assertEquals("json_schema", format.getString("type"))
        assertFalse(format.getJSONObject("schema").getBoolean("additionalProperties"))
        assertEquals(5, format.getJSONObject("schema").getJSONArray("required").length())
    }

    @Test fun retriesSchemaFailureOnce() =
        withServer(answer("schema_enforcement_failed", "{"), answer("end_turn")) { server, claude ->
            assertEquals("Yep! [time]?", runBlocking { claude.draftReply("s", "u") }.draft)
            assertEquals(2, server.requestCount)
        }

    @Test fun reportsRefusal() = withServer(answer("refusal", "")) { _, claude ->
        val e = assertThrows(AiException::class.java) { runBlocking { claude.draftReply("s", "u") } }
        assertEquals(AiException.Kind.REFUSED, e.kind)
    }

    /** Real server with a made-up key. Run with -e live true. */
    @Test fun reachesRealServer() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        val e = assertThrows(AiException::class.java) {
            runBlocking { ClaudeProvider("not-a-real-key", "claude-opus-5-6").draftReply("Reply briefly.", "Hi") }
        }
        assertEquals(e.message, AiException.Kind.BAD_KEY, e.kind)
    }

    @Test fun keyVaultRoundTrip() {
        val vault = AndroidKeyVault()
        val sealed = vault.encrypt("sk-secret")
        assertFalse(sealed.contains("sk-secret"))
        assertEquals("sk-secret", vault.decrypt(sealed))
        assertNull(vault.decrypt(sealed.dropLast(4) + "AAA="))
    }
}
