package com.mytwin.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.mytwin.AppGraph
import com.mytwin.MyTwinApp
import com.mytwin.ai.Tone

private val Light = lightColorScheme(
    primary = Color(0xFF1F5C57), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE8E3), onPrimaryContainer = Color(0xFF06201D),
    secondaryContainer = Color(0xFFD6E5E2), onSecondaryContainer = Color(0xFF12201E),
    background = Color(0xFFF7FAF9), surface = Color(0xFFF7FAF9), surfaceContainerHighest = Color(0xFFE6EEEC),
    surfaceContainer = Color(0xFFECF2F0),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF9FD8CF), onPrimary = Color(0xFF06302C),
    primaryContainer = Color(0xFF1F4A46), onPrimaryContainer = Color(0xFFCDE8E3),
    secondaryContainer = Color(0xFF2C3F3C), onSecondaryContainer = Color(0xFFD6E5E2),
    background = Color(0xFF101514), surface = Color(0xFF101514), surfaceContainerHighest = Color(0xFF222B29),
    surfaceContainer = Color(0xFF1A2220),
)

@Composable
fun MyTwinTheme(content: @Composable () -> Unit) =
    MaterialTheme(if (isSystemInDarkTheme()) Dark else Light, content = content)

@Composable
fun graph(): AppGraph = (LocalContext.current.applicationContext as MyTwinApp).graph

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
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
    singleLine = true,
)

/** One tap rewrites the draft in another tone. Undo shows only after a rewrite. */
@Composable
fun ToneChips(enabled: Boolean, onUndo: (() -> Unit)?, onTone: (Tone) -> Unit) {
    if (onUndo != null) AssistChip(
        onUndo, { Text("Undo") }, enabled = enabled,
        colors = AssistChipDefaults.assistChipColors(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer),
    )
    Tone.entries.forEach { tone -> AssistChip({ onTone(tone) }, { Text(tone.label) }, enabled = enabled) }
}

/** A text the user keeps for the AI. The Save button shows only when there is something to save. */
@Composable
fun SavedText(saved: String?, placeholder: String, actions: @Composable () -> Unit = {}, onSave: (String?) -> Unit) {
    var text by rememberSaveable(saved) { mutableStateOf(saved.orEmpty()) }
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3, placeholder = { Text(placeholder) })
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
