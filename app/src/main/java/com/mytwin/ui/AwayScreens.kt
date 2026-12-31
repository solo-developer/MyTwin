package com.mytwin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytwin.Edition
import com.mytwin.capture.Channel
import com.mytwin.capture.ReplySender
import com.mytwin.data.Away
import com.mytwin.data.AwayMode
import com.mytwin.data.AwayNote
import com.mytwin.data.Draft
import com.mytwin.data.nextTime
import com.mytwin.data.usualEnd
import com.mytwin.draft.Answered
import com.mytwin.draft.DraftPipeline
import kotlinx.coroutines.delay
import java.time.LocalTime

/** The away note that is on. Changes by itself when the note ends. */
@Composable
fun currentAway(): Away? {
    val prefs = graph().prefs
    val active by prefs.activeAway.collectAsStateWithLifecycle()
    val notes by prefs.awayNotes.collectAsStateWithLifecycle()
    var ended by remember { mutableIntStateOf(0) }
    val away = remember(active, notes, ended) { prefs.away() }
    LaunchedEffect(away) {
        if (away != null) {
            delay(away.until - System.currentTimeMillis())
            ended++
            prefs.endAwayIfOver()
        }
    }
    return away
}

/** Warns when a draft may still say that the user is away. */
@Composable
fun AwayEndedNote(draft: Draft) {
    val away = currentAway()
    if (remember(draft, away) { draft.awaySince != null && draft.awaySince != away?.since }) Note(DraftPipeline.AWAY_ENDED, NoteKind.NEEDS_YOU)
}

/** Who wrote while the user was away. Stays until they close it. */
@Composable
fun AwayRecapCard(onOpen: (Long) -> Unit) {
    val graph = graph()
    val context = LocalContext.current
    val ended = graph.prefs.endedAway.collectAsStateWithLifecycle().value ?: return
    val people by remember(graph, ended.from, ended.endedAt) { graph.recap.watch(ended) }.collectAsState(emptyList())
    var all by rememberSaveable(ended.from) { mutableStateOf(false) }
    if (people.isEmpty()) return

    Section("While you were away") {
        Hint(listOf(ended.name, "${graph.notifier.time(ended.from)} to ${graph.notifier.time(ended.endedAt)}").filter { it.isNotEmpty() }.joinToString(", "))
        (if (all) people else people.take(RECAP_ROWS)).forEach { p ->
            val label = if (p.draftId != null) "Open the draft" else "Open ${p.channel.label}"
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = label) { if (p.draftId != null) onOpen(p.draftId) else ReplySender.openApp(context, p.channel) }.padding(vertical = 6.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                Avatar(p.name, size = 36.dp)
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        when (p.answered) {
                            Answered.NO -> Pill("Needs an answer", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                            Answered.UNSURE -> Hint("Maybe answered")
                            Answered.YES -> Hint("Answered")
                        }
                    }
                    Text(p.lastText, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    p.sentForYou.lastOrNull()?.let {
                        val more = if (p.sentForYou.size > 1) " (${p.sentForYou.size} messages)" else ""
                        Hint("Sent for you$more: $it")
                    }
                }
            }
        }
        if (people.any { it.answered == Answered.UNSURE }) Hint("\"Maybe answered\" means you may have replied in the chat app, where MyTwin couldn't see it.")
        Row {
            if (people.size > RECAP_ROWS) TextButton({ all = !all }) { Text(if (all) "Show fewer" else "Show all ${people.size}") }
            TextButton(graph.prefs::closeEndedAway) { Text("Done") }
        }
    }
}

private const val RECAP_ROWS = 5

/** The saved notes, each with its switch. [onEdit] gets 0 for a new one. */
@Composable
fun AwayNotes(onEdit: (Long) -> Unit) {
    val graph = graph()
    val context = LocalContext.current
    val notes by graph.prefs.awayNotes.collectAsStateWithLifecycle()
    val away = currentAway()
    var asking by remember { mutableStateOf<AwayNote?>(null) }
    if (notes.isEmpty()) return ActionChip("Add away note", { onEdit(0) }, icon = TwinIcons.Clock)

    Section("Away notes") {
        notes.forEach { note ->
            val on = away?.takeIf { it.note.id == note.id }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable(onClickLabel = "Edit") { onEdit(note.id) }) {
                    Text(note.name, style = MaterialTheme.typography.bodyLarge)
                    Hint((if (on != null) "On until ${graph.notifier.time(on.until)}" else "Until ${clock(note.endMinute)}") + " · " + note.activeMode.label)
                }
                Switch(
                    on != null,
                    { turnOn ->
                        val until = usualEnd(note.endMinute)
                        if (!turnOn) graph.prefs.turnOffAway(inApp = true) else if (until != null) graph.prefs.turnOnAway(note.id, until) else asking = note
                    },
                    Modifier.semantics { contentDescription = note.name },
                )
            }
        }
        TextButton({ onEdit(0) }) { Text("Add away note") }
    }
    asking?.let { note ->
        Confirm(
            "Until when?", "The next ${clock(note.endMinute)} is more than 12 hours away. Pick when \"${note.name}\" should end this time.",
            "Pick a time", {
                asking = null
                val start = LocalTime.now().plusHours(1)
                pickClock(context, start.hour, start.minute) { h, m -> graph.prefs.turnOnAway(note.id, nextTime(h * 60 + m)) }
            }, { asking = null },
        )
    }
}

private val AwayMode.label get() = when (this) {
    AwayMode.DRAFT -> "Draft only"
    AwayMode.SEND_TEXT -> "Sends my text"
    AwayMode.SEND_AI -> "Sends AI replies"
}

private val AwayMode.what get() = when (this) {
    AwayMode.DRAFT -> "Drafts mention it. You tap Send."
    AwayMode.SEND_TEXT -> "Everyone who writes gets your own text by itself, once. The AI's draft still waits for your tap."
    AwayMode.SEND_AI -> "The AI's reply goes out without you reading it, up to ${DraftPipeline.MAX_ANSWERS} per person. " +
        "If it is urgent, needs a detail from you, or MyTwin hardly knows how you write to them, they get your own text instead."
}

@Composable
private fun clock(minuteOfDay: Int) = graph().notifier.time(nextTime(minuteOfDay))

@Composable
fun AwayScreen(noteId: Long, onClose: () -> Unit) {
    val prefs = graph().prefs
    val context = LocalContext.current
    val saved = remember(noteId) { prefs.awayNotes.value.firstOrNull { it.id == noteId } ?: AwayNote() }
    var name by rememberSaveable(noteId) { mutableStateOf(saved.name) }
    var text by rememberSaveable(noteId) { mutableStateOf(saved.text) }
    var end by rememberSaveable(noteId) { mutableIntStateOf(saved.endMinute) }
    var mode by rememberSaveable(noteId) { mutableStateOf(saved.mode) }
    var ownText by rememberSaveable(noteId) { mutableStateOf(saved.ownText) }
    var deleting by remember { mutableStateOf(false) }
    val automatic = Edition.canAutoSend && mode != AwayMode.DRAFT

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(if (saved.id == 0L) "New away note" else "Away note", style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("What people should know") {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name, only for you") }, placeholder = { Text("College") },
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), singleLine = true, shape = MaterialTheme.shapes.medium)
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3, label = { Text("What the AI may tell them") },
                    placeholder = { Text("I'm in college and can't check my phone much, so please don't send many messages until I'm back.") },
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), shape = MaterialTheme.shapes.medium)
                Hint("While the note is on, replies to everyone you switched on can mention this. It is sent to your AI provider.")
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Ends by itself at")
                    FilledTonalButton({ pickClock(context, end / 60, end % 60) { h, m -> end = h * 60 + m } }) { Text(clock(end)) }
                }
            }
            if (Edition.canAutoSend) Section("When someone writes") {
                Column(Modifier.selectableGroup()) {
                    AwayMode.entries.forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().selectable(mode == m, role = Role.RadioButton) { mode = m }.padding(vertical = 8.dp),
                            Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(mode == m, null, Modifier.size(24.dp))
                            Column(Modifier.weight(1f)) { Text(m.label, style = MaterialTheme.typography.bodyLarge); Hint(m.what) }
                        }
                    }
                }
                if (automatic) {
                    OutlinedTextField(ownText, { ownText = it }, Modifier.fillMaxWidth(), minLines = 2, label = { Text("Your own text, sent word for word") },
                        placeholder = { Text("In college till 4, will reply after!") },
                        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), shape = MaterialTheme.shapes.medium)
                    Note("These go out without your tap. WhatsApp's terms forbid automatic messages, so your account could be restricted. SMS may cost money.", NoteKind.PROBLEM)
                    if (Channel.TEAMS in Edition.channels) Hint("Teams and Viber are left out: messages there only get a draft, which waits for your tap.")
                }
            }
            if (saved.id != 0L) TextButton({ deleting = true }) { Text("Delete note", color = MaterialTheme.colorScheme.error) }
        }
        Surface(color = MaterialTheme.colorScheme.card) {
            Button(
                {
                    prefs.saveAway(AwayNote(saved.id, name.trim(), text.trim(), end, mode, ownText.trim()))
                    onClose()
                },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                enabled = name.isNotBlank() && text.isNotBlank() && (!automatic || ownText.isNotBlank()),
            ) { Text("Save") }
        }
    }
    if (deleting) Confirm(
        "Delete this note?", "If it is on, it is switched off too.", "Delete",
        { deleting = false; prefs.deleteAway(saved.id); onClose() }, { deleting = false },
    )
}
