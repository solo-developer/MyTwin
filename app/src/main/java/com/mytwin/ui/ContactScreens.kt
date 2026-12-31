package com.mytwin.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mytwin.Edition
import com.mytwin.ai.AiException
import com.mytwin.ai.Tone
import com.mytwin.capture.Channel
import com.mytwin.data.Contact
import com.mytwin.data.ContactSearch
import com.mytwin.history.LinkSuggester
import kotlinx.coroutines.launch

@Composable
fun ContactsScreen(search: String, onSearch: (String) -> Unit, channel: Channel?, onChannel: (Channel?) -> Unit, onOpen: (Long) -> Unit) {
    val graph = graph()
    val contacts by remember(graph) { graph.db.contacts().watchContacts() }.collectAsState(null)
    val identities by remember(graph) { graph.db.contacts().watchIdentities() }.collectAsState(emptyList())
    val everyone = contacts.orEmpty()
    val shown = remember(everyone, identities, search, channel) {
        val own = identities.groupBy { it.contactId }
        val query = ContactSearch(search)
        everyone.filter { c ->
            val theirs = own[c.id].orEmpty()
            (channel == null || theirs.any { it.channel == channel }) && query.matches(theirs.map { it.displayName } + c.name)
        }
    }
    // The chosen one stays even when its last person is gone, so that it can be switched off again.
    val channels = remember(identities, channel) { Channel.entries.filter { ch -> ch == channel || identities.any { it.channel == ch } } }
    BackHandler(search.isNotEmpty() || channel != null) { onSearch(""); onChannel(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
        item {
            Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ScreenTitle("Contacts", "Until you switch someone on, their new messages are not stored and nothing about them goes to the AI.")
                // Out of the way while searching, so that results fit above the keyboard. Not while only an app is
                // chosen: the chips would move away from the finger.
                if (search.isBlank()) Section("Import past chats") { ImportButtons(null) }
            }
        }
        if (contacts?.isEmpty() == true) item { EmptyState(TwinIcons.People, "Nobody yet", "People appear here after they message you.") }
        if (everyone.isNotEmpty()) item(key = "search") { SearchField(search, onSearch) }
        if (channels.size > 1 || channel != null) item(key = "channels") { ChannelFilter(channels, channel, onChannel) }
        if (everyone.isNotEmpty() && shown.isEmpty()) {
            val who = if (channel == null) "Nobody here" else "Nobody on ${channel.label}"
            item { EmptyState(Icons.Default.Search, "No match", if (search.isBlank()) "$who." else "$who has a name or number like \"${search.trim()}\".") }
        }
        itemsIndexed(shown, key = { _, c -> c.id }) { i, c ->
            GroupRow(i, shown.size, onClick = { onOpen(c.id) }) {
                Avatar(c.name)
                Column(Modifier.weight(1f)) {
                    Text(c.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ChannelTags(identities.filter { it.contactId == c.id }.map { it.channel }.distinct())
                }
                Switch(
                    c.enabled, { on -> graph.scope.launch { graph.setContactEnabled(c.id, on) } },
                    Modifier.semantics { contentDescription = "Draft replies for ${c.name}" },
                )
            }
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth().padding(bottom = 12.dp),
        placeholder = { Text("Search by name or number") },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = if (value.isEmpty()) null else ({ IconButton({ onChange("") }) { Icon(Icons.Default.Clear, "Clear search") } }),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        singleLine = true, shape = MaterialTheme.shapes.medium,
    )
}

/** Shows only people in one app. Tapping the chosen app again shows everyone. */
@Composable
private fun ChannelFilter(channels: List<Channel>, chosen: Channel?, onChoose: (Channel?) -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        channels.forEach { ch ->
            FilterChip(chosen == ch, { onChoose(ch.takeIf { it != chosen }) }, { Text(ch.label) }, leadingIcon = { ChannelDot(ch) })
        }
    }

@OptIn(ExperimentalLayoutApi::class)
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
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Channel.withHistory.forEach { ActionChip(it.label, { help = it }, channel = it) }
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

/** Null is the way the user usually writes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToneChoice(chosen: Tone?, onChoose: (Tone?) -> Unit) =
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf(null) + Tone.entries).forEach { tone ->
            FilterChip(chosen == tone, { onChoose(tone) }, { Text(tone?.label ?: "As I usually write") })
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
    val own = identities.filter { it.contactId == contactId }

    Column(Modifier.fillMaxSize()) {
        PersonHeader(c.name, own.map { it.channel }.distinct(), onClose)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("Drafting") {
                SwitchRow("Draft replies for ${c.name}", c.enabled) { on -> graph.scope.launch { graph.setContactEnabled(contactId, on) } }
                Hint("$count messages stored on this phone.")
            }

            Section("How you write to ${c.name}") {
                SavedText(
                    c.styleProfile, "Written by the AI with the first draft, once there are enough messages. You can also write it yourself.",
                    actions = { TextButton(enabled = !busy && c.enabled && count > 0, onClick = {
                        busy = true
                        status = "Reading your messages..."
                        scope.launch {
                            status = try {
                                own.forEach { graph.repo.syncSms(it) }
                                graph.profiler.rebuild(c, graph.ai())
                                "Profile updated."
                            } catch (e: AiException) {
                                e.message
                            }
                            busy = false
                        }
                    }) { Text("Build from messages") } },
                ) { text ->
                    graph.scope.launch { graph.db.contacts().setProfile(contactId, text, text != null, c.profileMessageCount) }
                    status = if (text != null) "Saved. MyTwin won't overwrite your version." else "Cleared. The AI will write a new one."
                }
                status?.let { Note(it) }
            }

            Section("Usual tone") {
                ToneChoice(c.tone) { graph.scope.launch { graph.db.contacts().setTone(contactId, it) } }
                Hint(
                    "New drafts for ${c.name} use this tone, in your own words. Serious messages get your normal style." +
                        if (Edition.canAutoSend) " So do replies an away note sends by itself." else "",
                )
            }

            Section("Notes about ${c.name}") {
                Hint("Facts the AI may use in replies to ${c.name}. They are sent to your AI provider with each of these drafts.")
                SavedText(c.notes, "For example: my sister, lives in Pokhara, two kids.") { graph.scope.launch { graph.db.contacts().setNotes(contactId, it) } }
            }

            Section("Chats") {
                own.forEach { i ->
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        ChannelDot(i.channel, Modifier.padding(end = 10.dp))
                        Text("${i.channel.label}: ${i.displayName}", Modifier.weight(1f).padding(vertical = 4.dp))
                        if (own.size > 1) TextButton({ graph.scope.launch { graph.repo.unlink(i.id) } }) { Text("Separate") }
                    }
                }
                val others = everyone.filter { it.id != contactId }
                others.firstOrNull { LinkSuggester.mayBeSame(it.name, c.name) }?.let { s ->
                    val where = identities.filter { it.contactId == s.id }.joinToString { it.channel.label }
                    TextButton({ linkTo = s }) { Text("Is this also ${s.name} on $where?") }
                }
                if (others.isNotEmpty()) TextButton({ linking = true }) { Text("Link another contact") }
                Text("Import past chats", style = MaterialTheme.typography.titleSmall)
                ImportButtons(contactId)
            }
            TextButton({ deleting = true }) { Text("Delete ${c.name} and all stored messages", color = MaterialTheme.colorScheme.error) }
        }
    }

    if (linking) AlertDialog(
        onDismissRequest = { linking = false },
        title = { Text("Who is the same person?") },
        text = {
            LazyColumn {
                items(everyone.filter { it.id != contactId }) { o ->
                    Row(
                        Modifier.fillMaxWidth().clickable { linking = false; linkTo = o }.padding(vertical = 8.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Avatar(o.name, size = 36.dp)
                        Text(o.name)
                    }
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
