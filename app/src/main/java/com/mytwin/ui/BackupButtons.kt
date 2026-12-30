package com.mytwin.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytwin.backup.BackupException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate

private const val MIN_PASSWORD = 8
private const val MAX_FILE = 200 * 1024 * 1024

/** Saves everything to a file the user picks a place for, and brings it back. */
@Composable
fun BackupButtons() {
    val graph = graph()
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val last by graph.prefs.lastBackup.collectAsStateWithLifecycle()
    var choosing by remember { mutableStateOf(false) }
    // Not saved with the screen's state, which Android writes to disk.
    var password by remember { mutableStateOf<String?>(null) }
    var file by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    /** Runs in the app's scope, so that leaving the screen doesn't stop it halfway. */
    fun work(call: suspend () -> String, onDone: () -> Unit = {}) {
        busy = true; done = null; problem = null
        val job = graph.scope.async {
            try {
                call() to null
            } catch (e: BackupException) {
                null to e.message
            } catch (_: IOException) {
                null to "The file couldn't be read or written."
            } catch (_: SecurityException) {
                null to "MyTwin has no access to this file. Pick it again."
            }
        }
        scope.launch {
            val (ok, error) = job.await()
            busy = false; done = ok; problem = error
            if (error == null) onDone()
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val chosen = password
        password = null
        if (uri == null) return@rememberLauncherForActivityResult
        work({
            // Android already made an empty file. Better none than one that looks like a backup.
            var written = false
            try {
                if (chosen == null) throw BackupException("Android closed MyTwin meanwhile, so nothing was saved. Try again.")
                val bytes = graph.backup.create(chosen)
                resolver.write(uri, bytes)
                written = true
            } finally {
                if (!written) runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            }
            graph.prefs.setLastBackup(System.currentTimeMillis())
            "Backup saved. Keep the password: without it, nobody can open the file."
        })
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file = it; problem = null }

    Text("Backup", style = MaterialTheme.typography.titleSmall)
    Hint(
        "Saves people, messages, notes and settings to a file locked with your password. API keys are left out. " +
            if (last == 0L) "No backup yet." else "Last backup: ${DateUtils.formatDateTime(LocalContext.current, last, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR)}.",
    )
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    done?.let { Note(it) }
    if (file == null) problem?.let { Note(it, NoteKind.PROBLEM) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton({ choosing = true }, enabled = !busy) { Text("Back up") }
        TextButton({ done = null; pick.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Restore a backup") }
    }

    if (choosing) PasswordDialog(
        "Choose a password", "You need it to restore the backup. If you forget it, nobody can recover it.", "Continue", twice = true, busy = false, problem = null,
        onCancel = { choosing = false },
    ) { choosing = false; password = it; save.launch("MyTwin ${LocalDate.now()}.mytwin") }

    file?.let { uri ->
        PasswordDialog(
            "Restore this backup?", "It replaces every person, message, note and setting in MyTwin now. Your AI provider stays as it is.",
            "Replace and restore", twice = false, busy = busy, problem = problem, onCancel = { file = null; problem = null },
        ) { typed ->
            work({
                val people = graph.backup.restore(resolver.read(uri), typed)
                "Restored ${if (people == 1) "1 person" else "$people people"}." + if (graph.providers.state.value.active == null) " Set up your AI provider in the AI tab to get drafts." else ""
            }) { file = null }
        }
    }
}

private suspend fun ContentResolver.write(uri: Uri, bytes: ByteArray) = withContext(Dispatchers.IO) {
    (openOutputStream(uri, "wt") ?: throw IOException()).use { it.write(bytes) }
}

private suspend fun ContentResolver.read(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
    (openInputStream(uri) ?: throw IOException()).use { input ->
        val out = ByteArrayOutputStream()
        val part = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(part)
            if (n < 0) break
            out.write(part, 0, n)
            if (out.size() > MAX_FILE) throw BackupException("This file is too big to be a MyTwin backup.")
        }
        out.toByteArray()
    }
}

@Composable
private fun PasswordDialog(
    title: String, text: String, action: String, twice: Boolean, busy: Boolean, problem: String?, onCancel: () -> Unit, onPassword: (String) -> Unit,
) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val tooShort = twice && first.length < MIN_PASSWORD
    val differs = twice && second.isNotEmpty() && second != first
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text)
                PasswordField("Password", first, !busy) { first = it }
                if (twice) {
                    PasswordField("Password again", second, true) { second = it }
                    if (differs) ErrorText("The two passwords are different.") else Hint("At least $MIN_PASSWORD characters.")
                }
                problem?.let { ErrorText(it) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton({ onPassword(first) }, enabled = !busy && first.isNotEmpty() && !tooShort && (!twice || second == first)) { Text(action) } },
        dismissButton = { TextButton(onCancel, enabled = !busy) { Text("Cancel") } },
    )
}

@Composable
private fun PasswordField(label: String, value: String, enabled: Boolean, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) }, singleLine = true,
    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    shape = MaterialTheme.shapes.medium,
)
