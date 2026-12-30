package com.mytwin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.ReplySender
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@Composable
fun DraftsScreen(onOpen: (Long) -> Unit, onSetup: (Int) -> Unit) {
    val graph = graph()
    val drafts by remember(graph) { graph.db.drafts().watchOpen() }.collectAsState(null)
    val contacts by remember(graph) { graph.db.contacts().watchContacts() }.collectAsState(null)
    val providers by graph.providers.state.collectAsStateWithLifecycle()
    val listening by CaptureStore.listenerConnected.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Drafts", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.headlineSmall) }
        if (!listening) item {
            Section("Turn on message reading") {
                Text("MyTwin needs access to notifications to see new messages.")
                TextButton({ onSetup(MainActivity.TAB_SETUP) }) { Text("Open setup") }
            }
        }
        if (providers.active == null) item {
            Section("Choose an AI provider") {
                Text("Nothing is drafted until one is active.")
                TextButton({ onSetup(MainActivity.TAB_AI) }) { Text("Set up AI") }
            }
        }
        if (contacts?.none { it.enabled } == true) item {
            Section("Switch on a contact") {
                Text("MyTwin only drafts for people you switch on. They appear after they message you, or when you import a chat.")
                TextButton({ onSetup(MainActivity.TAB_CONTACTS) }) { Text("Open contacts") }
            }
        } else if (drafts?.isEmpty() == true) item { Text("No drafts waiting.") }

        items(drafts.orEmpty(), key = { it.draft.id }) { d ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(d.draft.id) }) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val urgent = if (d.draft.urgency == "high") ", urgent" else ""
                    Text("${d.contactName} (${d.channel.label})$urgent", style = MaterialTheme.typography.titleMedium)
                    Hint(d.draft.incoming.last().take(120))
                    if (d.draft.status == DraftStatus.SCHEDULED) Text("Sending at ${graph.notifier.time(d.draft.sendAt ?: 0)}")
                    if (d.draft.status == DraftStatus.FAILED) ErrorText(d.draft.error ?: "No draft")
                    else Text(d.draft.reply, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item { Text("") }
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

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Reply to ${d.contactName}", style = MaterialTheme.typography.headlineSmall)
        Hint(d.channel.label)
        d.draft.incoming.forEach { Card { Text(it, Modifier.padding(12.dp)) } }
        if (d.draft.intent.isNotEmpty()) Hint("Intent: ${d.draft.intent}")

        when (d.draft.status) {
            DraftStatus.SENT -> { Text("Sent: ${d.draft.finalText}"); return@Column }
            DraftStatus.DISMISSED -> { Text("This draft is no longer needed."); return@Column }
            DraftStatus.SCHEDULED -> {
                Card(Modifier.fillMaxWidth()) { Text(d.draft.reply, Modifier.padding(12.dp)) }
                Text("Sending at ${graph.notifier.time(d.draft.sendAt ?: 0)}")
                notice?.let { Text(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = { sendNow(d.draft.reply) }) { Text("Send now") }
                    TextButton({ work({ graph.pipeline.unschedule(draftId) }) {} }, enabled = !busy) { Text("Change or cancel") }
                }
                return@Column
            }
            else -> Unit
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        d.draft.error?.let { ErrorText(it) }
        if (d.draft.status == DraftStatus.FAILED) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = { work({ graph.pipeline.retry(draftId) }) {} }) { Text("Try again") }
                TextButton({ graph.scope.launch { graph.pipeline.dismiss(draftId) }; onClose() }) { Text("Dismiss") }
            }
            return@Column
        }

        OutlinedTextField(text, { text = it; notice = null }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text("Your reply") })
        if (d.draft.missingInfo.isNotEmpty()) Text("Fill in: ${d.draft.missingInfo.joinToString("; ")}")
        if (d.draft.lowConfidence) Hint("Low confidence: there isn't enough history with ${d.contactName} yet to match your tone.")
        if (d.draft.contextStale) Hint("Context may be incomplete. Open this chat in ${d.channel.label} so MyTwin can see your recent replies.")

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToneChips(!busy, before?.let { { undo(it) } }) { rewrite(it.with(request)) }
        }
        RequestField(request, { request = it }, !busy) { rewrite(request.trim()) }
        if (d.draft.alternatives.isNotEmpty()) {
            Text("Other ways to answer", style = MaterialTheme.typography.titleSmall)
            d.draft.alternatives.forEach { alt ->
                Card(Modifier.fillMaxWidth().clickable(enabled = !busy) { text = alt }) { Text(alt, Modifier.padding(12.dp)) }
            }
        }
        notice?.let { Text(it) }
        val gap = d.draft.hasGap(text)
        if (gap) Hint("Replace the part in [brackets] to send.")
        if (later && !gap) LaterChips(d, text, !busy && text.isNotBlank()) { at ->
            work({ graph.pipeline.schedule(draftId, text, at) }) { ok ->
                if (ok) onClose() else notice = "${d.channel.label} no longer accepts a reply from here, so it can't be sent later."
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val canSend = !busy && text.isNotBlank() && !gap
            Button(enabled = canSend, onClick = { sendNow(text) }) { Text("Send") }
            TextButton({ later = !later }, enabled = canSend) { Text("Later") }
            TextButton({ graph.scope.launch { graph.pipeline.dismiss(draftId) }; onClose() }) { Text("Dismiss") }
        }
    }
}
