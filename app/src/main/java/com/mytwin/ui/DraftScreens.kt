package com.mytwin.ui

import android.text.format.DateUtils
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytwin.Edition
import com.mytwin.ai.DraftReport
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.capture.ReplySender
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import com.mytwin.data.DraftWithName
import com.mytwin.data.PromiseWithName
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@Composable
fun DraftsScreen(onOpen: (Long) -> Unit, onAway: (Long) -> Unit, onSetup: (Int) -> Unit) {
    val graph = graph()
    val drafts by remember(graph) { graph.db.drafts().watchOpen() }.collectAsState(null)
    val contacts by remember(graph) { graph.db.contacts().watchContacts() }.collectAsState(null)
    val providers by graph.providers.state.collectAsStateWithLifecycle()
    val listening by CaptureStore.listenerConnected.collectAsStateWithLifecycle()

    val imported by remember(graph) { graph.db.messages().watchAnyImported() }.collectAsState(false)
    val promises by remember(graph) { graph.db.reminders().watchPromises() }.collectAsState(emptyList())
    val active by graph.prefs.active.collectAsStateWithLifecycle()
    val someoneOn = contacts?.any { it.enabled }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            val waiting = drafts?.size ?: 0
            ScreenTitle("Drafts", if (waiting == 0) null else if (waiting == 1) "1 reply waiting for you" else "$waiting replies waiting for you")
        }
        item { OnOffCard(active) }
        item { AwayRecapCard(onOpen) }
        if (active) item { AwayNotes(onAway) }
        if (active && (!listening || providers.active == null || someoneOn == false)) item {
            Section("Finish setting up") {
                SetupStep(listening, "Turn on message reading", "MyTwin needs access to notifications to see new messages.", "Open setup") { onSetup(MainActivity.TAB_SETUP) }
                SetupStep(providers.active != null, "Choose an AI provider", "Nothing is drafted until one is active.", "Set up AI") { onSetup(MainActivity.TAB_AI) }
                if (Channel.SMS !in Edition.channels) SetupStep(
                    imported, "Import a past chat",
                    "MyTwin learns your tone from it. Without one, the first drafts sound general.", "Open contacts",
                ) { onSetup(MainActivity.TAB_CONTACTS) }
                SetupStep(
                    someoneOn == true, "Switch on a contact",
                    "MyTwin only drafts for people you switch on. They appear after they message you, or when you import a chat.", "Open contacts",
                ) { onSetup(MainActivity.TAB_CONTACTS) }
            }
        }
        if (active && someoneOn == true && drafts?.isEmpty() == true) item {
            EmptyState(TwinIcons.Chats, "No drafts waiting", "When someone you switched on messages you, a reply in your own words appears here.")
        }
        items(drafts.orEmpty(), key = { it.draft.id }) { d -> DraftCard(d, Modifier.animateItem()) { onOpen(d.draft.id) } }
        if (promises.isNotEmpty()) item { Promises(promises) }
    }
}

/** Turns MyTwin itself on and off, for example when there is no working API key. */
@Composable
private fun OnOffCard(active: Boolean) {
    val graph = graph()
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.card) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            SwitchRow("MyTwin", active) { graph.setActive(it) }
            if (!active) Box(Modifier.padding(bottom = 10.dp)) {
                Hint(
                    "No drafts, no requests to your AI provider, and nothing is sent by itself. " +
                        "Messages from people you switched on are still saved, so MyTwin keeps learning how you write.",
                )
            }
        }
    }
}

@Composable
private fun Promises(promises: List<PromiseWithName>) {
    val graph = graph()
    val context = LocalContext.current
    Section("Things you promised") {
        promises.forEach { p ->
            val at = DateUtils.formatDateTime(
                context, p.reminder.dueAt,
                DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL,
            )
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.reminder.text, style = MaterialTheme.typography.bodyLarge)
                    Hint("${p.contactName}, ${if (p.reminder.shownAt == null) "reminder $at" else "reminded $at"}")
                }
                TextButton({ graph.scope.launch { graph.reminders.done(p.reminder.id) } }) { Text("Done") }
            }
        }
    }
}

@Composable
private fun SetupStep(done: Boolean, title: String, why: String, action: String, onOpen: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(12.dp)) {
        if (done) Icon(Icons.Default.CheckCircle, "Done", Modifier.size(24.dp), c.primary)
        else Box(Modifier.size(24.dp).border(2.dp, c.outline, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (done) c.onSurfaceVariant else c.onSurface)
            if (!done) {
                Hint(why)
                FilledTonalButton(onOpen, Modifier.padding(top = 4.dp)) { Text(action) }
            }
        }
    }
}

@Composable
private fun DraftCard(d: DraftWithName, modifier: Modifier, onOpen: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val time = graph().notifier.time(d.draft.sendAt ?: 0)
    Surface(onOpen, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = c.card) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(d.contactName, Modifier.padding(end = 12.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.contactName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ChannelTags(listOf(d.channel))
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Hint(ago(d.draft.incomingAt))
                    if (d.draft.urgency == "high") Pill("Urgent", c.errorContainer, c.onErrorContainer)
                }
            }
            TheirBubble(d.draft.incoming.last(), maxLines = 2)
            if (d.draft.status == DraftStatus.FAILED) Note(d.draft.error ?: "No draft", NoteKind.PROBLEM)
            else MyBubble(d.draft.reply, maxLines = 3)
            if (d.draft.status == DraftStatus.SCHEDULED) SendingAt(time)
            else if (d.draft.status == DraftStatus.READY && d.draft.needsInput) Pill("Needs a detail from you", c.tertiaryContainer, c.onTertiaryContainer)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DraftEditor(draftId: Long, onClose: () -> Unit) {
    val graph = graph()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val row by remember(graph, draftId) { graph.db.drafts().watch(draftId) }.collectAsState(null)
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    val d = row ?: return
    // A new version from the AI replaces the text; typing does not.
    var text by rememberSaveable(draftId, d.draft.reply) { mutableStateOf(d.draft.reply) }

    var request by rememberSaveable(draftId) { mutableStateOf("") }

    fun <T> work(call: suspend () -> T, then: (T) -> Unit) {
        busy = true
        notice = null
        // Runs in the app's scope so leaving the screen doesn't waste the request.
        val job = graph.scope.async { call() }
        scope.launch { then(job.await()); busy = false }
    }
    // The draft before the last rewrite, with the text the user had then.
    var before by remember(draftId) { mutableStateOf<Draft?>(null) }
    fun rewrite(how: String) {
        val old = d.draft.copy(text = text, finalText = null)
        work({ graph.pipeline.rewrite(draftId, old.text, how) }) { new ->
            // Setting the text is needed when the AI returns the stored draft after the user typed something else.
            if (new != null) { text = new; request = ""; before = old }
        }
    }
    fun undo(old: Draft) = work({ graph.pipeline.restore(old) }) { if (it) { text = old.text; before = null } }

    fun sendNow(reply: String) {
        busy = true
        scope.launch {
            if (graph.pipeline.send(draftId, reply)) onClose() else {
                val opened = ReplySender.copyAndOpen(context, d.draft.packageName, reply)
                notice = "${d.channel.label} no longer accepts a reply from here, so nothing was sent. " +
                    if (opened) "The text is copied: paste it in the chat." else "The text is copied."
            }
            busy = false
        }
    }
    var later by rememberSaveable(draftId) { mutableStateOf(false) }

    var reporting by rememberSaveable(draftId) { mutableStateOf(false) }
    // What the AI wrote, not what the user made of it.
    if (reporting) ReportDialog((listOf(d.draft.text) + d.draft.alternatives).joinToString("\n\n")) { reporting = false }

    fun dismiss() { graph.scope.launch { graph.pipeline.dismiss(draftId) }; onClose() }
    val active by graph.prefs.active.collectAsStateWithLifecycle()
    val status = d.draft.status
    val gap = d.draft.hasGap(text)

    Column(Modifier.fillMaxSize()) {
        PersonHeader(d.contactName, listOf(d.channel), onClose)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { d.draft.incoming.forEach { TheirBubble(it) } }
            if (d.draft.intent.isNotEmpty()) Hint("Intent: ${d.draft.intent}")

            when (status) {
                DraftStatus.SENT -> { MyBubble(d.draft.finalText.orEmpty()); Note("Sent.") }
                DraftStatus.DISMISSED -> Note("This draft is no longer needed.")
                DraftStatus.SCHEDULED -> {
                    MyBubble(d.draft.reply)
                    SendingAt(graph.notifier.time(d.draft.sendAt ?: 0))
                }
                DraftStatus.FAILED -> Note(d.draft.error ?: "No draft", NoteKind.PROBLEM)
                DraftStatus.READY -> {
                    d.draft.error?.let { Note(it, NoteKind.PROBLEM) }
                    AwayEndedNote(d.draft)
                    TextField(
                        text, { text = it; notice = null }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("Your reply") }, shape = MyShape, colors = replyColors(),
                    )
                    if (d.draft.missingInfo.isNotEmpty()) Note("Fill in: ${d.draft.missingInfo.joinToString("; ")}", NoteKind.NEEDS_YOU)
                    if (d.draft.lowConfidence) Hint("Low confidence: there isn't enough history with ${d.contactName} yet to match your tone.")
                    if (d.draft.contextStale) Hint(
                        if (d.channel.needsCare) "Context may be incomplete: MyTwin can't see replies you wrote in ${d.channel.label} itself."
                        else if (Edition.readsOpenChats) "Context may be incomplete. Open this chat in ${d.channel.label} so MyTwin can see your recent replies."
                        else "Context may be incomplete: MyTwin can't see replies you wrote in ${d.channel.label} itself. Importing the chat again adds them.",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToneChips(!busy, before?.let { { undo(it) } }) { rewrite(it.with(request)) }
                    }
                    RequestField(request, { request = it }, !busy) { rewrite(request.trim()) }
                    if (d.draft.alternatives.isNotEmpty()) {
                        Text("Other ways to answer", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall)
                        d.draft.alternatives.forEach { alt -> OptionBubble(alt, !busy) { text = alt } }
                    }
                    if (DraftReport.isAvailable) TextButton({ reporting = true }) { Text("Report this draft") }
                }
            }
        }

        // Always in view, so sending never needs a scroll.
        if (status != DraftStatus.SENT && status != DraftStatus.DISMISSED) Surface(color = MaterialTheme.colorScheme.card) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
                notice?.let { Note(it, NoteKind.PROBLEM) }
                if (status == DraftStatus.READY && gap) Hint("Replace the part in [brackets] to send.")
                if (status == DraftStatus.READY && active && later && !gap) LaterChips(d, text, !busy && text.isNotBlank()) { at ->
                    work({ graph.pipeline.schedule(draftId, text, at) }) { ok ->
                        if (ok) onClose() else notice = "${d.channel.label} no longer accepts a reply from here, so it can't be sent later."
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    when (status) {
                        DraftStatus.SCHEDULED -> {
                            TextButton({ work({ graph.pipeline.unschedule(draftId) }) {} }, enabled = !busy) { Text("Change or cancel") }
                            Spacer(Modifier.weight(1f))
                            SendButton("Send now", !busy) { sendNow(d.draft.reply) }
                        }
                        DraftStatus.FAILED -> {
                            TextButton(::dismiss) { Text("Dismiss") }
                            Spacer(Modifier.weight(1f))
                            Button(enabled = !busy, onClick = { work({ graph.pipeline.retry(draftId) }) {} }) { Text("Try again") }
                        }
                        else -> {
                            val canSend = !busy && text.isNotBlank() && !gap
                            TextButton(::dismiss) { Text("Dismiss") }
                            Spacer(Modifier.weight(1f))
                            if (active) LaterButton(canSend) { later = !later }
                            SendButton("Send", canSend) { sendNow(text) }
                        }
                    }
                }
            }
        }
    }
}
