package com.mytwin.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytwin.Edition
import com.mytwin.capture.Channel
import com.mytwin.history.ImportException
import com.mytwin.history.ImportReader
import com.mytwin.history.ImportedChat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Imports an exported chat, shared from WhatsApp or picked in the Contacts tab. */
class ImportActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val uris = when (intent.action) {
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        }
        val channel = intent.getStringExtra(EXTRA_CHANNEL)?.let { name -> Channel.entries.firstOrNull { it.name == name } }
        val contactId = intent.getLongExtra(EXTRA_CONTACT, -1).takeIf { it >= 0 }
        setContent {
            MyTwinTheme {
                val prefs = graph().prefs
                val agreed by prefs.privacyRead.collectAsStateWithLifecycle()
                Scaffold { p ->
                    // A chat can be shared here before the app was ever opened.
                    if (Edition.needsConsent && !agreed) Box(Modifier.padding(p)) { PrivacyScreen(onContinue = prefs::setPrivacyRead, onDecline = ::finish) }
                    else ImportScreen(uris, channel, contactId, Modifier.padding(p), ::finish)
                }
            }
        }
    }

    companion object {
        private const val EXTRA_CHANNEL = "channel"
        private const val EXTRA_CONTACT = "contact"

        fun intent(context: Context, uris: List<Uri>, channel: Channel, contactId: Long?): Intent =
            Intent(context, ImportActivity::class.java).setAction(Intent.ACTION_SEND_MULTIPLE)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                .putExtra(EXTRA_CHANNEL, channel.name).putExtra(EXTRA_CONTACT, contactId ?: -1L)
    }
}

@Composable
private fun ImportScreen(uris: List<Uri>, channel: Channel?, contactId: Long?, modifier: Modifier, onDone: () -> Unit) {
    val graph = graph()
    val resolver = androidx.compose.ui.platform.LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var chats by remember { mutableStateOf<List<ImportedChat>?>(null) }
    var chosen by remember { mutableStateOf<ImportedChat?>(null) }
    var me by remember { mutableStateOf<String?>(null) }
    var enable by remember { mutableStateOf(false) }
    var contactName by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<String?>(null) }

    fun choose(chat: ImportedChat, all: List<ImportedChat>) {
        chosen = chat
        // The user is the one who isn't the chat's title, or who appears in most chats.
        me = chat.participants.singleOrNull { it != chat.title && chat.title in chat.participants }
            ?: chat.participants.maxByOrNull { p -> all.count { p in it.participants } }.takeIf { all.size > 1 }
    }

    LaunchedEffect(uris) {
        try {
            contactName = contactId?.let { graph.db.contacts().contact(it) }?.also { enable = it.enabled }?.name
            val found = withContext(Dispatchers.IO) { ImportReader(resolver).read(uris, channel?.takeIf { it != Channel.WHATSAPP }) }
            chats = found
            found.singleOrNull()?.let { choose(it, found) }
        } catch (e: ImportException) {
            error = e.message
        } catch (_: IOException) {
            error = "The file couldn't be read."
        } catch (_: SecurityException) {
            error = "MyTwin has no access to this file. Share it again."
        }
        busy = false
    }

    LazyColumn(modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenTitle("Import chat") }
        if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        error?.let { e -> item { Note(e, NoteKind.PROBLEM); TextButton(onDone) { Text("Close") } } }
        done?.let { d -> item { Note(d); Button(onDone, Modifier.padding(top = 12.dp)) { Text("Done") } } }
        val chat = chosen
        if (done != null || error != null) Unit
        else if (chat == null) {
            item { if (chats != null) Text("Which chat?", style = MaterialTheme.typography.titleMedium) }
            items(chats.orEmpty()) { c ->
                Surface({ choose(c, chats.orEmpty()) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.card) {
                    Row(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Avatar(c.title)
                        Column {
                            Text(c.title, style = MaterialTheme.typography.bodyLarge)
                            Hint("${c.channel.label}, ${c.lines.size} messages")
                        }
                    }
                }
            }
        } else item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${chat.channel.label} chat \"${chat.title}\" with ${chat.lines.size} messages")
                Section("Which one is you?") {
                    chat.participants.forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().selectable(me == p, role = Role.RadioButton) { me = p }.heightIn(min = 48.dp),
                            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                        ) {
                            RadioButton(me == p, null)
                            Text(p)
                        }
                    }
                }
                val name = contactName ?: chat.title
                Section("Drafting") {
                    SwitchRow("Draft replies for $name", enable) { enable = it }
                    Hint("The messages are stored on this phone. They only go to your AI provider when this is on.")
                }
                Button(enabled = me != null && !busy, onClick = {
                    busy = true
                    scope.launch {
                        val id = graph.repo.importChat(chat, me!!, contactId)
                        // Only ever switches on here: turning off belongs to the contact screen.
                        if (enable) graph.setContactEnabled(id, true)
                        busy = false
                        done = "Imported. ${if (enable) "Drafts are on for $name." else "Drafts are off for $name until you switch them on in Contacts."}"
                    }
                }) { Text("Import") }
            }
        }
    }
}
