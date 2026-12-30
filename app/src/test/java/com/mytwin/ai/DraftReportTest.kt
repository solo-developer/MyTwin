package com.mytwin.ai

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftReportTest {
    @Test fun sendsTheDraftOnlyWhenIncluded() = runBlocking<Unit> {
        MockWebServer().use { server ->
            server.enqueue(MockResponse())
            server.enqueue(MockResponse())
            val url = server.url("/report").toString()
            assertTrue(DraftReport("Sexual", "", null, "Claude").send(url))
            val without = server.takeRequest().body.readUtf8()
            assertTrue(without, "\"draft\":null" in without && "\"reason\":\"Sexual\"" in without)
            assertTrue(DraftReport("Sexual", "", "a \"bad\" one", "Claude").send(url))
            assertTrue("a \\\"bad\\\" one" in server.takeRequest().body.readUtf8())
        }
    }

    @Test fun saysSoWhenItDidNotArrive() = runBlocking<Unit> {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(500))
        val url = server.url("/report").toString()
        val report = DraftReport("Sexual", "", null, "Claude")
        assertFalse(report.send(url))
        server.shutdown()
        assertFalse(report.send(url))
    }
}
