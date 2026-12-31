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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytwin.BuildConfig
import com.mytwin.Edition
import com.mytwin.ai.DraftReport
import com.mytwin.ai.ProviderId
import com.mytwin.capture.Channel

/**
 * Says where messages go. Every line here is a promise: change it together with the code it
 * describes, mainly PromptBuilder, ContactMask, DraftPipeline, StyleProfiler and MessageRepo.
 *
 * [onContinue] and [onDecline] are set on the first launch, before anything is set up; [onBack] when opened
 * from Setup. Where consent is needed, this is what the user agrees to, so it must name all data used.
 */
@Composable
fun PrivacyScreen(onBack: (() -> Unit)? = null, onContinue: (() -> Unit)? = null, onDecline: () -> Unit = {}) = Column(Modifier.fillMaxSize()) {
    val providers by graph().providers.state.collectAsStateWithLifecycle()
    if (onBack != null) IconButton(onBack, Modifier.padding(start = 4.dp, top = 8.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenTitle(
            "We can't see your messages",
            // What the user agrees to comes first, so that nobody can agree without having seen it.
            (if (Edition.needsConsent) "To draft replies, MyTwin reads message notifications from WhatsApp, Messenger, Instagram and, if you switch it on, Teams, even while MyTwin is closed, and sends chats of people you switch on to an AI provider you choose.\n\n" else "") +
                "MyTwin has no server. Your messages, contacts, drafts and API keys are never sent to us.",
        )
        Topic(Icons.Default.Lock, "What is stored on your phone") {
            Text("Messages, drafts, notes and settings are kept in MyTwin's private storage. Other apps can't open it, and Android's backups leave it out. API keys are also encrypted.")
            Text("If you make a backup in Setup, it is one file, locked with your password, in the place you choose. It holds your messages but no API keys.")
            Text("There is no account to create, and no ads, analytics or crash reports.")
            if (DraftReport.isAvailable) Text("The one exception is a draft you choose to report: we receive only what the report shows you.")
        }
        Topic(Icons.AutoMirrored.Filled.Send, "What leaves your phone") {
            Text("An AI writes the drafts, so it has to read the chat. For people you switch on, MyTwin sends these to the AI provider you choose:")
            Point("Their name and new messages")
            Point("Your recent conversation with them")
            Point("Samples of your past messages, and drafts you changed, to match your tone")
            Point("Your notes about them and about yourself, the tone you picked for them, and your away note while it is on")
            Point("Replies you send from MyTwin, to look for promises, if you switch that on under Reminders")
            Text("Emails, phone numbers and other long numbers, such as cards, are hidden first: the AI sees \"[number 1]\", and your phone puts the real one back into the draft. Names are still sent. A detail written in an unusual way, such as in words, can be missed.")
            Text("This goes straight from your phone to the provider, using your own API key. The provider's privacy policy says how long it is kept and what it is used for.")
            Note(
                when (val active = providers.active) {
                    null -> "No provider is active, so no messages are being sent."
                    ProviderId.CUSTOM -> "Active now: your custom server."
                    else -> "Active now: ${active.label}, by ${active.company}."
                },
            )
            if (Edition.canAutoSend) Text("Nothing is sent to people without your tap, unless you switch on an away note that you set to send by itself.")
            Hint("To keep messages off the internet, run an AI on your own computer and add it as a custom server.")
        }
        Topic(TwinIcons.People, "You choose who") {
            Point("Everyone is off at first. While someone is off, MyTwin keeps their name, the app they used and when they wrote, but not their new messages.")
            Point("Chats you import are stored on this phone, but not sent until you switch that person on.")
            if (Channel.SMS in Edition.channels) Point("Only your SMS app, WhatsApp, Messenger, Instagram and, if you switch them on, Teams and Viber are read, although Android's notification permission covers every app. Group chats are ignored.")
            else Point("Only WhatsApp, Messenger, Instagram and, if you switch it on, Teams are read, although Android's notification permission covers every app. Group chats are ignored.")
            if (Edition.readsOpenChats) Point("Password fields are never read. Messages with one-time codes are skipped, but an unusual one can be missed.")
            else Point("Messages with one-time codes are skipped, but an unusual one can be missed.")
            Hint("Other people's words are sent too. Consider whether they would mind before you switch them on.")
        }
        Topic(Icons.Default.Delete, "Deleting your data") {
            Text("Delete one person in Contacts, or everything with \"Delete all data\" in Setup. This can't remove what your AI provider already received, so ask the provider about that.")
        }
    }
    // Always in view, so the way on never needs a scroll.
    if (onContinue != null) Surface(color = MaterialTheme.colorScheme.card) {
        Column(Modifier.fillMaxWidth().padding(16.dp, 10.dp), Arrangement.spacedBy(8.dp)) {
            if (Edition.needsConsent) {
                Hint("If you agree, MyTwin reads and stores messages as described here. Before anything goes to an AI provider, you choose the provider and are asked again.")
                PrivacyPolicyLink()
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    TextButton(onDecline, Modifier.weight(1f)) { Text("No thanks") }
                    Button(onContinue, Modifier.weight(1f)) { Text("I agree") }
                }
            } else {
                Hint("You can read this again in Setup.")
                Button(onContinue, Modifier.fillMaxWidth()) { Text("Continue") }
            }
        }
    }
}

/** The full policy on the web, which Google Play wants reachable from the app. */
@Composable
fun PrivacyPolicyLink() {
    val browser = LocalUriHandler.current
    if (BuildConfig.PRIVACY_URL.isNotEmpty()) TextButton({ browser.openUri(BuildConfig.PRIVACY_URL) }) { Text("Privacy policy") }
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
