package com.mytwin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mytwin.ai.DraftReport
import kotlinx.coroutines.launch

private val Reasons = listOf("Offensive or hateful", "Sexual", "Dangerous or harmful", "Something else")

/** Reports a bad draft without leaving the app. Shows everything that will be sent. */
@Composable
fun ReportDialog(draft: String, onClose: () -> Unit) {
    val providers = graph().providers
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf<String?>(null) }
    var comment by remember { mutableStateOf("") }
    var include by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (sent) "Report sent" else "Report this draft") },
        text = {
            if (sent) Text("Thank you. This helps us stop drafts like it.")
            else Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Reasons.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().selectable(reason == r, role = Role.RadioButton) { reason = r }.heightIn(min = 48.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        RadioButton(reason == r, null)
                        Text(r)
                    }
                }
                OutlinedTextField(
                    comment, { comment = it }, Modifier.fillMaxWidth(), label = { Text("What was wrong? (optional)") },
                    maxLines = 4, shape = MaterialTheme.shapes.medium,
                )
                SwitchRow("Include the draft's text", include) { include = it }
                if (include) Note(draft)
                Hint(
                    "This goes to the makers of MyTwin: the reason, your comment, which AI wrote it and the app version" +
                        (if (include) ", and the draft shown above." else ".") + " The chat and the person's name are not added.",
                )
                if (failed) Note("The report wasn't sent. Check your connection and try again.", NoteKind.PROBLEM)
            }
        },
        confirmButton = {
            if (sent) TextButton(onClose) { Text("Done") }
            else TextButton(enabled = reason != null && !busy, onClick = {
                busy = true
                failed = false
                scope.launch {
                    val state = providers.state.value
                    // Not the model or address of a custom server: those are the user's own.
                    val ai = state.active?.let { it.label + if (it.baseUrl != null || it.name == "CLAUDE") " ${state.configs.getValue(it).model}" else "" } ?: "none"
                    sent = DraftReport(reason!!, comment.trim(), draft.takeIf { include }, ai).send()
                    failed = !sent
                    busy = false
                }
            }) { Text("Send report") }
        },
        dismissButton = { if (!sent) TextButton(onClose) { Text("Cancel") } },
    )
}
