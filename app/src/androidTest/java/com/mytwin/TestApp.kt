package com.mytwin

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.mytwin.ai.AiProvider
import com.mytwin.ai.AiRequest
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.data.AppDatabase
import com.mytwin.debug.FakeMessageReceiver
import com.mytwin.debug.FakeReplyReceiver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.rules.ExternalResource
import java.util.concurrent.CopyOnWriteArrayList

/** An AI that records what it was asked. */
class FakeAi : AiProvider {
    val requests = CopyOnWriteArrayList<AiRequest>()
    val draftRequests get() = requests.filter { "draft" in it.schema.toString() }
    @Volatile var failure: Exception? = null
    @Volatile var draft = "Yes, 6pm!"
    @Volatile var missing = "[]"
    @Volatile var urgency = "normal"
    @Volatile var promise = ""
    @Volatile var remindAt = ""
    val promiseRequests get() = requests.filter { "remindAt" in it.schema.toString() }
    /** While set, answers wait for it, like a slow provider. */
    @Volatile var hold: CompletableDeferred<Unit>? = null

    override suspend fun completeJson(request: AiRequest): String {
        requests += request
        hold?.await()
        failure?.let { throw it }
        return if ("remindAt" in request.schema.toString()) {
            """{"promise":"$promise","remindAt":"$remindAt"}"""
        } else if ("draft" in request.schema.toString()) {
            """{"intent":"plan","urgency":"$urgency","draft":"$draft","alternatives":["Can't, sorry"],"missingInfo":$missing}"""
        } else """{"profile":"Short and casual."}"""
    }
}

/** Runs the real services against an empty in-memory app, never the user's data. */
class TestApp(private val waitMs: Long = 300, private val fakeAi: Boolean = true) : ExternalResource() {
    val inst = InstrumentationRegistry.getInstrumentation()!!
    val context: Context = inst.targetContext
    val ai = FakeAi()
    lateinit var graph: AppGraph
    private val app get() = context.applicationContext as MyTwinApp

    override fun before() {
        context.getSystemService(NotificationManager::class.java).cancelAll()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        graph = AppGraph(context, db, ".test", waitMs, if (fakeAi) ({ ai }) else null)
        graph.prefs.clear()
        graph.providers.clear()
        graph.prefs.setPrivacyRead()
        app.testGraph = graph
        inst.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        if (Channel.SMS in Edition.channels) inst.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.READ_SMS)
        shell("cmd notification allow_listener ${context.packageName}/com.mytwin.capture.MessageListenerService")
        assertTrue("listener never connected", waitFor { CaptureStore.listenerConnected.value })
        CaptureStore.clear()
        FakeReplyReceiver.replies.clear()
    }

    override fun after() {
        runBlocking { graph.pipeline.forgetEverything() }
        graph.prefs.clear()
        graph.providers.clear()
        app.testGraph = null
        context.getSystemService(NotificationManager::class.java).cancelAll()
    }

    fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(inst.uiAutomation.executeShellCommand(command)).use { String(it.readBytes()) }

    fun waitFor(timeoutMs: Long = 10_000, check: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) { if (check()) return true; Thread.sleep(40) }
        return check()
    }

    fun post(channel: Channel, sender: String, text: String, group: String? = null) = FakeMessageReceiver().onReceive(
        context,
        Intent().putExtra("channel", channel.name).putExtra("sender", sender).putExtra("text", text).putExtra("group", group),
    )
}
