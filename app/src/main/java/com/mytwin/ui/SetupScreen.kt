package com.mytwin.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytwin.Edition
import com.mytwin.ai.AiException
import com.mytwin.capture.CaptureStore
import com.mytwin.capture.Channel
import com.mytwin.capture.MessageListenerService
import com.mytwin.data.GeneralProfile
import com.mytwin.draft.StyleProfiler
import com.mytwin.screen.ReadResult
import com.mytwin.screen.ScreenStore
import kotlinx.coroutines.launch

@Composable
private fun PermissionRow(icon: ImageVector, label: String, why: String, on: Boolean, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        IconBadge(icon, on)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Hint(why)
        }
        if (on) Pill("On", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, Icons.Default.Check)
        else FilledTonalButton(onOpen) { Text("Turn on") }
    }
}

private fun Context.has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

@SuppressLint("BatteryLife") // See the permission in the manifest.
@Composable
fun SetupScreen(onPrivacy: () -> Unit) {
    val graph = graph()
    val context = LocalContext.current
    val activity = LocalActivity.current
    // Permissions change outside the app, so check again on every return.
    var checked by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { checked++ }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        checked++
        // After two refusals Android stops asking, so the button has to lead to the settings page.
        if (!ok && activity?.shouldShowRequestPermissionRationale(Manifest.permission.READ_SMS) == false) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
        }
    }
    val listener by CaptureStore.listenerConnected.collectAsStateWithLifecycle()
    val screenOn by ScreenStore.connected.collectAsStateWithLifecycle()
    val channels by graph.prefs.channels.collectAsStateWithLifecycle()
    val screenReading by graph.prefs.screenReading.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf(false) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenTitle("Setup")
        Section("Permissions") {
            val granted = remember(checked) {
                Triple(
                    context.getSystemService(NotificationManager::class.java).areNotificationsEnabled(), context.has(Manifest.permission.READ_SMS),
                    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
                )
            }
            val exact = remember(checked) { graph.sendLater.isExact }
            PermissionRow(Icons.Default.Notifications, "Read message notifications", "To see new messages. Required.", listener) {
                context.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        ComponentName(context, MessageListenerService::class.java).flattenToString(),
                    ),
                )
            }
            PermissionRow(TwinIcons.Chats, "Show notifications", "To tell you when a draft is ready.", granted.first) {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
            }
            if (Channel.SMS in Edition.channels) PermissionRow(Icons.Default.Email, "Read SMS history", "To learn your tone from past texts.", granted.second) {
                ask.launch(Manifest.permission.READ_SMS)
            }
            if (Edition.readsOpenChats) PermissionRow(TwinIcons.Eye, "Read open chats", "To see replies you type in WhatsApp, Messenger and Instagram.", screenOn) {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            if (Edition.asksForExactTiming) PermissionRow(TwinIcons.Clock, "Send timed replies on time", "Otherwise they can go out some minutes late when the phone is asleep.", exact) {
                context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri()))
            }
            PermissionRow(TwinIcons.Battery, "Run in the background", "Some phones stop apps to save battery.", granted.third) {
                context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri()))
            }
            Hint("If a setting is greyed out, open MyTwin's App info, tap the menu and choose \"Allow restricted settings\".")
        }
        AboutYou()
        ReminderSettings()
        Section("Platforms") {
            Edition.channels.forEach { ch -> SwitchRow(ch.label, ch in channels) { graph.prefs.setChannel(ch, it) } }
            if (Channel.TEAMS in Edition.channels) Hint("Teams is off until you switch it on. Messages from people you switch on go to your AI provider, so check that your work or school allows it.")
            if (Channel.VIBER in Edition.channels) Hint("Viber is off until you switch it on. Its rules restrict AI and automated tools, so your account could be restricted. MyTwin never answers there without your tap.")
            if (Edition.readsOpenChats) SwitchRow("Read open chats", screenReading, graph.prefs::setScreenReading)
        }
        if (Edition.readsOpenChats) ScreenCheck()
        Section("Your data") {
            Text("MyTwin has no server, so we can't see your messages. They are stored on this phone, and only the AI provider you choose receives them, to write drafts.")
            TextButton(onPrivacy) { Text("Where your messages go") }
            PrivacyPolicyLink()
            BackupButtons()
            TextButton({ deleting = true }) { Text("Delete all data", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (deleting) Confirm(
        "Delete all data?", "This removes every contact, message, draft, style profile, setting and API key from MyTwin. Your chat apps are not affected.",
        "Delete everything", { deleting = false; graph.scope.launch { graph.deleteEverything() } }, { deleting = false },
    )
}

@Composable
private fun AboutYou() {
    val graph = graph()
    val scope = rememberCoroutineScope()
    val aboutMe by graph.prefs.aboutMe.collectAsStateWithLifecycle()
    val general by graph.prefs.generalProfile.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    Section("Notes about you") {
        Hint("Facts the AI may use in replies to anyone. They are sent to your AI provider with every draft, so leave out what only some people should know.")
        SavedText(aboutMe, "For example: I work until 6 on weekdays, and I don't drive.", onSave = graph.prefs::setAboutMe)
    }
    Section("How you write in general") {
        Hint("Used for people MyTwin has little history with.")
        SavedText(
            general.text, "Written by the AI when it's first needed, once there are enough messages. You can also write it yourself.",
            actions = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    status = "Reading your messages..."
                    scope.launch {
                        status = try {
                            if (graph.profiler.rebuildGeneral(graph.ai()) != null) "Profile updated."
                            else "Not enough messages yet. It needs ${StyleProfiler.MIN_GENERAL} of yours to people you switched on."
                        } catch (e: AiException) {
                            e.message
                        }
                        busy = false
                    }
                }) { Text("Build from messages") }
            },
        ) { text ->
            graph.prefs.setGeneralProfile(GeneralProfile(text, edited = text != null, messageCount = general.messageCount))
            status = if (text != null) "Saved. MyTwin won't overwrite your version." else "Cleared. The AI will write a new one."
        }
        status?.let { Note(it) }
    }
}

@Composable
private fun ReminderSettings() {
    val prefs = graph().prefs
    val choice by prefs.reminders.collectAsStateWithLifecycle()
    Section("Reminders") {
        SwitchRow("Messages you haven't answered", choice.unanswered) { prefs.setReminders(choice.copy(unanswered = it)) }
        if (choice.unanswered) Row(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Hint("Remind me after")
            listOf(1, 3, 6).forEach { h ->
                FilterChip(choice.afterHours == h, { prefs.setReminders(choice.copy(afterHours = h)) }, { Text("$h h") })
            }
        }
        Hint("Once for each draft, sooner if it is urgent, and never between 22:00 and 8:00. If MyTwin can't tell whether you answered in the chat app, it stays quiet.")
        SwitchRow("Things you promised", choice.promises) { prefs.setReminders(choice.copy(promises = it)) }
        Hint("After each reply you send from MyTwin, your AI provider is asked whether you promised something, such as \"I'll send it tonight\". That is one more small request each time.")
    }
}

/** Shows whether open chats are read correctly, and saves masked layouts for building new readers. */
@Composable
private fun ScreenCheck() {
    val results by ScreenStore.results.collectAsStateWithLifecycle()
    val saving by ScreenStore.saveLayouts.collectAsStateWithLifecycle()
    val saved by ScreenStore.savedLayouts.collectAsStateWithLifecycle()
    Section("Check chat reading") {
        Text("Open a one-to-one chat in each app, then come back here.")
        SwitchRow("Save masked layouts (letters become x, numbers become 9)", saving) { ScreenStore.saveLayouts.value = it }
        Channel.withHistory.forEach { channel ->
            val layout = if (channel in saved) " Layout saved." else ""
            when (val r = results[channel]) {
                null, ReadResult.NotAChat -> Text("${channel.label}: no chat opened yet.$layout")
                is ReadResult.Unrecognized -> Text("${channel.label}: not readable. ${r.reason}$layout")
                is ReadResult.Chat -> {
                    val kind = if (r.chat.isGroup) ", group (ignored)" else ""
                    Text("${channel.label}: ${r.chat.contactName}$kind, ${r.chat.messages.size} messages.$layout")
                    r.chat.messages.takeLast(6).forEach { Hint("${if (it.fromMe) "Me" else "Them"}: ${it.text}") }
                }
            }
        }
    }
}
