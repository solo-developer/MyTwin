package com.mytwin.ui

import android.app.TimePickerDialog
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.mytwin.AppGraph
import com.mytwin.MyTwinApp
import com.mytwin.ai.Tone
import com.mytwin.data.DraftWithName
import com.mytwin.data.nextTime
import com.mytwin.draft.ReplyTiming
import java.time.LocalTime

@Composable
fun graph(): AppGraph = (LocalContext.current.applicationContext as MyTwinApp).graph

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.card) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
fun Hint(text: String) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
fun ErrorText(text: String) = Text(text, color = MaterialTheme.colorScheme.error)

@Composable
fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row toggles, and screen readers announce it as one labelled switch.
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(on, null)
    }
}

/** Asks the AI to rewrite the draft in the user's own words. */
@Composable
fun RequestField(value: String, onChange: (String) -> Unit, enabled: Boolean, onSubmit: () -> Unit) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth(), enabled = enabled,
    label = { Text("Tell the AI what to say") },
    placeholder = { Text("For example: yes, but after 6") },
    trailingIcon = { TextButton(onSubmit, enabled = enabled && value.isNotBlank()) { Text("Rewrite") } },
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Go),
    keyboardActions = KeyboardActions(onGo = { if (value.isNotBlank()) onSubmit() }),
    singleLine = true, shape = MaterialTheme.shapes.medium,
)

/** One tap rewrites the draft in another tone. Undo shows only after a rewrite. */
@Composable
fun ToneChips(enabled: Boolean, onUndo: (() -> Unit)?, onTone: (Tone) -> Unit) {
    if (onUndo != null) ActionChip("Undo", onUndo, enabled, TwinIcons.Undo, strong = true)
    Tone.entries.forEach { tone -> ActionChip(tone.label, { onTone(tone) }, enabled) }
}

/** One tap picks when the reply goes out. [onPick] gets the time to send at. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LaterChips(d: DraftWithName, reply: String, enabled: Boolean, onPick: (Long) -> Unit) {
    val graph = graph()
    val pipeline = graph.pipeline
    val context = LocalContext.current
    val usual by produceState<Long?>(null, d.contactId) { value = pipeline.usualGap(d.contactId) }
    val suggested = ReplyTiming.suggest(usual, reply, System.currentTimeMillis() - d.draft.incomingAt)
    fun wait(ms: Long) = onPick(System.currentTimeMillis() + ms)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionChip("~${ReplyTiming.label(suggested)}${if (usual != null) " (usual)" else ""}", { wait(suggested) }, enabled, TwinIcons.Clock, strong = true)
            listOf(30_000L, 10 * 60_000L, 60 * 60_000L).filter { it != suggested }.forEach { ms ->
                ActionChip(ReplyTiming.label(ms), { wait(ms) }, enabled)
            }
            ActionChip("Pick a time", { pickTime(context, onPick) }, enabled)
        }
        if (!graph.sendLater.isExact) Hint("It can go out some minutes late if the phone is asleep. To always send on time, allow it in Setup.")
        Hint("After a long wait, ${d.channel.label} may no longer accept it. MyTwin tells you if so.")
    }
}

/** The next time the clock shows what the user picks, so always within 24 hours. */
private fun pickTime(context: Context, onPick: (Long) -> Unit) {
    val now = LocalTime.now()
    pickClock(context, now.hour, now.minute) { hour, minute -> onPick(nextTime(hour * 60 + minute)) }
}

/** Asks for a time of day, starting at the given one. */
fun pickClock(context: Context, hour: Int, minute: Int, onPick: (Int, Int) -> Unit) =
    TimePickerDialog(context, { _, h, m -> onPick(h, m) }, hour, minute, DateFormat.is24HourFormat(context)).show()

/** A text the user keeps for the AI. The Save button shows only when there is something to save. */
@Composable
fun SavedText(saved: String?, placeholder: String, actions: @Composable () -> Unit = {}, onSave: (String?) -> Unit) {
    var text by rememberSaveable(saved) { mutableStateOf(saved.orEmpty()) }
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3, placeholder = { Text(placeholder) }, shape = MaterialTheme.shapes.medium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (text.trim() != saved.orEmpty()) Button({ onSave(text.trim().ifEmpty { null }) }) { Text("Save") }
        actions()
    }
}

@Composable
fun Confirm(title: String, text: String, action: String, onConfirm: () -> Unit, onCancel: () -> Unit) = AlertDialog(
    onDismissRequest = onCancel,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton(onConfirm) { Text(action) } },
    dismissButton = { TextButton(onCancel) { Text("Cancel") } },
)
