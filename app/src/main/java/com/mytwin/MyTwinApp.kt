package com.mytwin

import android.app.Application
import android.content.Context
import com.mytwin.ai.AiException
import com.mytwin.ai.AiProvider
import com.mytwin.ai.ProviderSettings
import com.mytwin.backup.Backup
import com.mytwin.capture.CaptureStore
import com.mytwin.data.AppDatabase
import com.mytwin.data.AppPrefs
import com.mytwin.data.EndedAway
import com.mytwin.data.MessageRepo
import com.mytwin.draft.AwayRecap
import com.mytwin.draft.DraftNotifier
import com.mytwin.draft.DraftPipeline
import com.mytwin.draft.QuietAlarms
import com.mytwin.draft.Reminders
import com.mytwin.draft.SendLater
import com.mytwin.draft.StyleProfiler
import com.mytwin.screen.ScreenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MyTwinApp : Application() {
    private val realGraph by lazy { AppGraph(this, AppDatabase.create(this)) }

    /** Tests swap in their own, so they never touch real chats, keys or settings. */
    @Volatile var testGraph: AppGraph? = null

    val graph: AppGraph get() = testGraph ?: realGraph
}

/** Everything the app is made of, wired by hand. */
class AppGraph(
    private val context: Context,
    val db: AppDatabase,
    prefsSuffix: String = "",
    waitMs: Long = 5_000,
    private val provider: (() -> AiProvider)? = null,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs = AppPrefs(context.getSharedPreferences("app$prefsSuffix", Context.MODE_PRIVATE))
    val providers = ProviderSettings.create(context, "providers$prefsSuffix")
    val repo = MessageRepo(db, Edition.smsHistory(context))
    val profiler = StyleProfiler(db, prefs)
    val notifier = DraftNotifier(context)
    val sendLater = SendLater(context)
    val alarms = QuietAlarms(context)
    val recap = AwayRecap(db, repo)
    val reminders = Reminders(db, prefs, notifier, ::ai)
    val pipeline = DraftPipeline(context, db, repo, profiler, notifier, scope, ::ai, { prefs.aboutMe.value },
        prefs::away, sendLater, reminders, { it in prefs.channels.value }, { prefs.active.value && prefs.reminders.value.unanswered }, { prefs.active.value }, waitMs)

    val backup = Backup(db, prefs, pipeline)

    init {
        // Also brings the notification back after a restart.
        scope.launch { combine(prefs.activeAway, prefs.awayNotes) { _, _ -> prefs.away() }.collect(notifier::showAway) }
        scope.launch { prefs.activeAway.collect { alarms.set(QuietAlarms.AWAY_OVER, it?.until) } }
        scope.launch { db.reminders().watchNext().distinctUntilChanged().collect { alarms.set(QuietAlarms.REMIND, it) } }
        scope.launch { prefs.endedAway.collect { if (it == null) notifier.cancelRecap() else announce(it) } }
    }

    /** The AI for anything about the user's chats. Refuses while MyTwin is off, so that nothing can ask it then. */
    fun ai(): AiProvider {
        if (!prefs.active.value) throw AiException(AiException.Kind.NOT_SET_UP, "MyTwin is off. Turn it on at the top of Drafts first.")
        return provider?.invoke() ?: providers.active()
    }

    /** Turns MyTwin itself on or off. Counts at once; the returned job tidies up or catches up. */
    fun setActive(on: Boolean): Job {
        prefs.setActive(on)
        // Otherwise automatic replies would start again by surprise when MyTwin is turned back on.
        if (!on) prefs.turnOffAway(inApp = true)
        return scope.launch { if (on) pipeline.onTurnedOn() else pipeline.onTurnedOff() }
    }

    /** Tells the user what happened while they were away, once. Called by the alarm, and by whatever else notices that the time is up. */
    suspend fun endAwayIfOver() {
        prefs.endAwayIfOver()
        prefs.endedAway.value?.let { announce(it) }
    }

    private suspend fun announce(ended: EndedAway) {
        if (!prefs.announceEndedAway(ended)) return
        db.contacts().enabledSms().forEach { repo.syncSms(it) }
        notifier.showRecap(recap.load(ended))
    }

    suspend fun setContactEnabled(contactId: Long, on: Boolean) {
        db.contacts().setEnabled(contactId, on)
        if (on) pipeline.onContactEnabled(contactId)
    }

    suspend fun deleteContact(contactId: Long) {
        val identities = db.contacts().identitiesOf(contactId)
        identities.flatMap { db.drafts().open(it.id) }.forEach { pipeline.forget(it.id) }
        identities.flatMap { db.reminders().promisesTo(it.id) }.forEach { notifier.cancelPromise(it.id) }
        db.contacts().deleteContact(contactId)
    }

    /** Deletes every message, contact, draft, setting and API key. */
    suspend fun deleteEverything() = withContext(Dispatchers.IO) {
        pipeline.forgetEverything()
        db.clearAllTables()
        prefs.clear()
        providers.clear()
        CaptureStore.clear()
        ScreenStore.clear()
        File(context.filesDir, "layouts").deleteRecursively()
        Unit
    }
}
