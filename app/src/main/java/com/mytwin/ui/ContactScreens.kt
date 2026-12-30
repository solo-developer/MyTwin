package com.mytwin.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mytwin.ai.AiException
import com.mytwin.ai.ProviderId
import com.mytwin.capture.Channel
import com.mytwin.data.Contact
import com.mytwin.history.LinkSuggester
import kotlinx.coroutines.launch

@Composable
fun ContactsScreen(onOpen: (Long) -> Unit) {
    val graph = graph()
    val contacts by remember(graph) { graph.db.contacts().watchContacts() }.collectAsState(null)
    val identities by remember(graph) { graph.db.contacts().watchIdentities() }.collectAsState(emptyList())
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        item {
            Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Contacts", style = MaterialTheme.typography.headlineSmall)
                Hint("Until you switch someone on, their new messages are not stored and nothing about them goes to the AI.")
                ImportButtons(null)
                if (contacts?.isEmpty() == true) Text("Nobody yet. People appear here after they message you.")
            }
        }
        items(contacts.orEmpty(), key = Contact::id) { c ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(c.id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(c.name)
                    Hint(identities.filter { it.contactId == c.id }.map { it.channel.label }.distinct().joinToString())
                }
                Switch(c.enabled, { on -> graph.scope.launch { graph.setContactEnabled(c.id, on) } })
            }
        }
    }
}

@Composable
private fun ImportButtons(contactId: Long?) {
    val context = LocalContext.current
    var channel by rememberSaveable { mutableStateOf(Channel.WHATSAPP) }
    var help by remember { mutableStateOf<Channel?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            context.startActivity(ImportActivity.intent(context, uris, channel, contactId))
        }
    }
    Text("Import past chats", style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(Channel.WHATSAPP, Channel.MESSENGER, Channel.INSTAGRAM).forEach { TextButton({ help = it }) { Text(it.label) } }
    }
    help?.let { h ->
        AlertDialog(
            onDismissRequest = { help = null },
            title = { Text("Import from ${h.label}") },
            text = {
                Text(
                    if (h == Channel.WHATSAPP) {
                        "In WhatsApp, open the chat, tap the menu, then More > Export chat > Without media, and choose MyTwin. " +
                            "You can also pick a file you exported earlier."
                    } else {
                        "In ${h.label}'s account settings, ask for a download of your information. Choose messages only, and the JSON format. " +
                            "When it's ready, pick the zip file or a message_1.json from it."
                    },
                )
            },
            confirmButton = { TextButton({ channel = h; help = null; pick.launch(arrayOf("*/*")) }) { Text("Pick a file") } },
            dismissButton = { TextButton({ help = null }) { Text("Close") } },
        )
    }
}

@Composable
fun ContactScreen(contactId: Long, onClose: () -> Unit) {
    val graph = graph()
    val scope = rememberCoroutineScope()
    val contact by remember(graph, contactId) { graph.db.contacts().watchContact(contactId) }.collectAsState(null)
    val everyone by remember(graph) { graph.db.contacts().watchContacts() }.collectAsState(emptyList())
    val identities by remember(graph) { graph.db.contacts().watchIdentities() }.collectAsState(emptyList())
    val count by remember(graph, contactId) { graph.db.messages().watchCount(contactId) }.collectAsState(0)
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var linking by remember { mutableStateOf(false) }
    var linkTo by remember { mutableStateOf<Contact?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val c = contact ?: return
    var profile by rememberSaveable(contactId, c.styleProfile) { mutableStateOf(c.styleProfile.orEmpty()) }
    val own = identities.filter { it.contactId == contactId }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(c.name, style = MaterialTheme.typography.headlineSmall)
        SwitchRow("Draft replies for ${c.name}", c.enabled) { on -> graph.scope.launch { graph.setContactEnabled(contactId, on) } }
        Hint("$count messages stored on this phone.")

        Section("How you write to ${c.name}") {
            OutlinedTextField(
                profile, { profile = it }, Modifier.fillMaxWidth(), minLines = 3,
                placeholder = { Text("Written by the AI with the first draft, once there are enough messages. You can also write it yourself.") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (profile.trim() != c.styleProfile.orEmpty()) Button({
                    graph.scope.launch {
                        val text = profile.trim().ifEmpty { null }
                        graph.db.contacts().setProfile(contactId, text, text != null, c.profileMessageCount)
                    }
                    status = "Saved. MyTwin won't overwrite your version."
                }) { Text("Save") }
                TextButton(enabled = !busy && c.enabled && count > 0, onClick = {
                    busy = true
                    status = "Reading your messages..."
                    scope.launch {
                        status = try {
                            own.forEach { graph.repo.syncSms(it) }
                            graph.profiler.rebuild(c, graph.providers.active())
                            "Profile updated."
                        } catch (e: AiException) {
                            e.message
                        }
                        busy = false
                    }
                }) { Text("Build from messages") }
            }
            status?.let { Text(it) }
        }

        Section("Chats") {
            own.forEach { i ->
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("${i.channel.label}: ${i.displayName}", Modifier.weight(1f))
                    if (own.size > 1) TextButton({ graph.scope.launch { graph.repo.unlink(i.id) } }) { Text("Separate") }
                }
            }
            val others = everyone.filter { it.id != contactId }
            others.firstOrNull { LinkSuggester.mayBeSame(it.name, c.name) }?.let { s ->
                val where = identities.filter { it.contactId == s.id }.joinToString { it.channel.label }
                TextButton({ linkTo = s }) { Text("Is this also ${s.name} on $where?") }
            }
            if (others.isNotEmpty()) TextButton({ linking = true }) { Text("Link another contact") }
            ImportButtons(contactId)
        }
        TextButton({ deleting = true }) { Text("Delete ${c.name} and all stored messages", color = MaterialTheme.colorScheme.error) }
    }

    if (linking) AlertDialog(
        onDismissRequest = { linking = false },
        title = { Text("Who is the same person?") },
        text = {
            LazyColumn {
                items(everyone.filter { it.id != contactId }) { o ->
                    Text(o.name, Modifier.fillMaxWidth().clickable { linking = false; linkTo = o }.padding(12.dp))
                }
            }
        },
        confirmButton = { TextButton({ linking = false }) { Text("Cancel") } },
    )
    linkTo?.let { o ->
        Confirm(
            "Link ${o.name} with ${c.name}?",
            "Their chats are used together for tone and context. Drafts will follow ${c.name}'s on/off switch.", "Link",
            { linkTo = null; graph.scope.launch { graph.repo.link(contactId, o.id) } }, { linkTo = null },
        )
    }
    if (deleting) Confirm(
        "Delete ${c.name}?", "This removes their stored messages, drafts and style profile from MyTwin. Your chat apps are not affected.", "Delete",
        { deleting = false; graph.scope.launch { graph.deleteContact(contactId) }; onClose() }, { deleting = false },
    )
}
