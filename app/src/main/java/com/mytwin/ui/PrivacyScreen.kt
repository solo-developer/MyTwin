package com.mytwin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytwin.ai.ProviderId

/**
 * Says where messages go. Every line here is a promise: change it together with the code it
 * describes, mainly PromptBuilder, DraftPipeline, StyleProfiler and MessageRepo.
 *
 * [onContinue] is set on the first launch, before anything is set up; [onBack] when opened from Setup.
 */
@Composable
fun PrivacyScreen(onBack: (() -> Unit)? = null, onContinue: (() -> Unit)? = null) = Column(Modifier.fillMaxSize()) {
    val providers by graph().providers.state.collectAsStateWithLifecycle()
    if (onBack != null) IconButton(onBack, Modifier.padding(start = 4.dp, top = 8.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenTitle("We can't see your messages", "MyTwin has no server. Your messages, contacts, drafts and API keys are never sent to us.")
        Topic(Icons.Default.Lock, "What is stored on your phone") {
            Text("Messages, drafts, notes and settings are kept in MyTwin's private storage. Other apps can't open it, and it is never backed up. API keys are also encrypted.")
            Text("There is no account to create, and no ads, analytics or crash reports.")
        }
        Topic(Icons.AutoMirrored.Filled.Send, "What leaves your phone") {
            Text("An AI writes the drafts, so it has to read the chat. For people you switch on, MyTwin sends these to the AI provider you choose:")
            Point("Their name and new messages")
            Point("Your recent conversation with them")
            Point("Samples of your past messages, and drafts you changed, to match your tone")
            Point("Your notes about them and about yourself")
            Text("This goes straight from your phone to the provider, using your own API key. The provider's privacy policy says how long it is kept and what it is used for.")
            Note(
                when (val active = providers.active) {
                    null -> "No provider is active, so no messages are being sent."
                    ProviderId.CUSTOM -> "Active now: your custom server."
                    else -> "Active now: ${active.label}, by ${active.company}."
                },
            )
            Hint("To keep messages off the internet, run an AI on your own computer and add it as a custom server.")
        }
        Topic(TwinIcons.People, "You choose who") {
            Point("Everyone is off at first. While someone is off, MyTwin keeps their name, the app they used and when they wrote, but not their new messages.")
            Point("Chats you import are stored on this phone, but not sent until you switch that person on.")
            Point("Only your SMS app, WhatsApp, Messenger and Instagram are read, although Android's notification permission covers every app. Group chats are ignored.")
            Point("Password fields are never read. Messages with one-time codes are skipped, but an unusual one can be missed.")
            Hint("Other people's words are sent too. Consider whether they would mind before you switch them on.")
        }
        Topic(Icons.Default.Delete, "Deleting your data") {
            Text("Delete one person in Contacts, or everything with \"Delete all data\" in Setup. This can't remove what your AI provider already received, so ask the provider about that.")
        }
    }
    // Always in view, so the way on never needs a scroll.
    if (onContinue != null) Surface(color = MaterialTheme.colorScheme.card) {
        Column(Modifier.fillMaxWidth().padding(16.dp, 10.dp), Arrangement.spacedBy(8.dp)) {
            Hint("You can read this again in Setup.")
            Button(onContinue, Modifier.fillMaxWidth()) { Text("Continue") }
        }
    }
}

@Composable
private fun Topic(icon: ImageVector, title: String, content: @Composable () -> Unit) =
    Surface(Modifier.fillMaxWidth(), MaterialTheme.shapes.large, MaterialTheme.colorScheme.card) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(icon)
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }

@Composable
private fun Point(text: String) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("•", color = MaterialTheme.colorScheme.primary)
    Text(text)
}
