package com.mytwin.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.mytwin.MyTwinApp
import com.mytwin.data.Draft
import com.mytwin.data.DraftStatus
import com.mytwin.data.DraftWithName
import com.mytwin.draft.CopyAndOpenActivity
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** A small box over whatever app is open, to change a draft and send it without going to MyTwin. */
class EditReplyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val draftId = intent.getLongExtra(MainActivity.EXTRA_DRAFT, -1)
        setContent {
            MyTwinTheme {
                val graph = graph()
                // A list, to tell "still loading" (null) from "deleted" (empty).
                val rows by remember(graph) { graph.db.drafts().watch(draftId).map(::listOfNotNull) }.collectAsState(null)
                val row = rows?.firstOrNull()
                if (row != null) EditBox(row, ::finish)
                else if (rows != null) LaunchedEffect(Unit) { finish() }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // A scheduled reply must not go out while it is being changed.
        val draftId = intent.getLongExtra(MainActivity.EXTRA_DRAFT, -1)
        (application as MyTwinApp).graph.run { scope.launch { pipeline.unschedule(draftId) } }
    }

    companion object {
        fun intent(context: Context, draftId: Long): Intent =
            Intent(context, EditReplyActivity::class.java).putExtra(MainActivity.EXTRA_DRAFT, draftId)
                // Different per draft: otherwise Android would bring back the box of another person's draft.
                .setData("mytwin:draft/$draftId".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

@Composable
private fun EditBox(d: DraftWithName, onClose: () -> Unit) {
    val graph = graph()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    fun atEnd(text: String) = TextFieldValue(text, TextRange(text.length))
    var reply by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(atEnd(d.draft.reply)) }
    // The version being edited isn't offered again. Follows taps, not typing, so the box doesn't jump.
    var picked by rememberSaveable { mutableStateOf(d.draft.reply) }
    var busy by remember { mutableStateOf(false) }
    var request by rememberSaveable { mutableStateOf("") }
    val open = d.draft.status == DraftStatus.READY
    val gap = d.draft.hasGap(reply.text)
    val sent = d.draft.status == DraftStatus.SENT

    // The draft before the last rewrite, with the text the user had then.
    var before by remember { mutableStateOf<Draft?>(null) }
    fun show(text: String) { picked = text; reply = atEnd(text) }
    fun rewrite(how: String) {
        busy = true
        val old = d.draft.copy(text = reply.text.trim(), finalText = null)
        // Runs in the app's scope so closing the box doesn't waste the request.
        val job = graph.scope.async { graph.pipeline.rewrite(old.id, old.text, how) }
        scope.launch {
            job.await()?.let { show(it); request = ""; before = old }
            busy = false
        }
    }
    fun undo(old: Draft) {
        busy = true
        scope.launch {
            if (graph.pipeline.restore(old)) { show(old.text); before = null }
            busy = false
        }
    }

    var later by rememberSaveable { mutableStateOf(false) }
    fun sendLater(at: Long) {
        busy = true
        scope.launch {
            // If it can't be scheduled, a notification offers to copy the reply.
            graph.pipeline.schedule(d.draft.id, reply.text.trim(), at)
            onClose()
        }
    }

    Box(
        Modifier.fillMaxSize()
            // Tapping outside closes the box, unless that would lose what was typed.
            .pointerInput(d.draft.reply) { detectTapGestures { if (reply.text == d.draft.reply && request.isBlank()) onClose() } }
            .safeDrawingPadding().padding(12.dp),
        Alignment.BottomCenter,
    ) {
        Surface(
            Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } },
            shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Text("Reply to ${d.contactName} (${d.channel.label})", style = MaterialTheme.typography.titleMedium)
                    Text(
                        d.draft.incoming.last(), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        reply, { reply = it }, Modifier.fillMaxWidth().focusRequester(focus),
                        enabled = !busy, label = { Text("Your reply") }, maxLines = 5,
                    )
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    if (open) {
                        // One line that scrolls sideways, to keep the box small.
                        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                            ToneChips(!busy, before?.let { { undo(it) } }) { rewrite(it.with(request)) }
                        }
                        RequestField(request, { request = it }, !busy) { rewrite(request.trim()) }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    d.draft.error?.let { ErrorText(it) }
                    if (d.draft.missingInfo.isNotEmpty()) Text("Fill in: ${d.draft.missingInfo.joinToString("; ")}")
                    if (gap) Hint("Replace the part in [brackets] to send.")
                    if (open && d.draft.finalText != null && d.draft.error == null) {
                        Hint("This reply is no longer scheduled. Send it, or pick a new time.")
                    }
                    if (sent) Hint("This reply was already sent.")
                    if (d.draft.status == DraftStatus.DISMISSED && !busy) {
                        Hint("This chat has moved on: a newer message arrived, or it was already answered.")
                    }
                    (listOf(d.draft.text) + d.draft.alternatives).filter { it != picked }.distinct().forEach { other ->
                        Card(Modifier.fillMaxWidth().clickable(enabled = !busy) { picked = other; reply = atEnd(other) }) {
                            Text(other, Modifier.padding(12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (later && open && !gap) LaterChips(d, reply.text.trim(), !busy && reply.text.isNotBlank(), ::sendLater)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton(onClose) { Text("Cancel") }
                    if (open) TextButton({ later = !later }, enabled = !busy && !gap && reply.text.isNotBlank()) { Text("Later") }
                    Button(enabled = !busy && !sent && !gap && reply.text.isNotBlank(), onClick = {
                        busy = true
                        scope.launch {
                            val text = reply.text.trim()
                            if (!graph.pipeline.send(d.draft.id, text)) {
                                context.startActivity(CopyAndOpenActivity.intent(context, d.draft.packageName, text))
                            }
                            onClose()
                        }
                    }) { Text("Send") }
                }
            }
        }
    }
}
