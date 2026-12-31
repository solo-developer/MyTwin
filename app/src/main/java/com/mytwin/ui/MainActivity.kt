package com.mytwin.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytwin.capture.Channel
import com.mytwin.capture.MessageListenerService

class MainActivity : ComponentActivity() {
    /** Set when a draft notification was tapped. */
    private var requestedDraft by mutableStateOf<Long?>(null)
    /** Set when a notification about all drafts was tapped. */
    private var showDrafts by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) requestedDraft = intent.draftId()
        setContent {
            MyTwinTheme {
                var tab by rememberSaveable { mutableIntStateOf(0) }
                var draftId by rememberSaveable { mutableStateOf<Long?>(null) }
                var contactId by rememberSaveable { mutableStateOf<Long?>(null) }
                /** Kept here so that it is still there after looking at someone. */
                var contactSearch by rememberSaveable { mutableStateOf("") }
                var contactChannel by rememberSaveable { mutableStateOf<Channel?>(null) }
                /** 0 for a new note. */
                var awayId by rememberSaveable { mutableStateOf<Long?>(null) }
                var privacy by rememberSaveable { mutableStateOf(false) }
                requestedDraft?.let { draftId = it; contactId = null; awayId = null; privacy = false; tab = 0; requestedDraft = null }
                if (showDrafts) { draftId = null; contactId = null; awayId = null; privacy = false; tab = 0; showDrafts = false }
                BackHandler(draftId != null || contactId != null || awayId != null || privacy) {
                    if (draftId != null) draftId = null else if (contactId != null) contactId = null else if (awayId != null) awayId = null else privacy = false
                }

                val prefs = graph().prefs
                val privacyRead by prefs.privacyRead.collectAsStateWithLifecycle()
                if (!privacyRead) {
                    Scaffold { insets -> Box(Modifier.padding(insets)) { PrivacyScreen(onContinue = { privacy = false; tab = 0; prefs.setPrivacyRead() }, onDecline = ::finish) } }
                    return@MyTwinTheme
                }

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            TABS.forEachIndexed { i, (label, icon) ->
                                NavigationBarItem(
                                    selected = tab == i,
                                    onClick = { tab = i; draftId = null; contactId = null; contactSearch = ""; contactChannel = null; awayId = null; privacy = false },
                                    icon = { Icon(icon, null) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    },
                ) { insets ->
                    // Keeps text fields and buttons above the keyboard.
                    Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
                        val draft = draftId
                        val contact = contactId
                        val away = awayId
                        when {
                            draft != null -> DraftEditor(draft) { draftId = null }
                            contact != null -> ContactScreen(contact) { contactId = null }
                            away != null -> AwayScreen(away) { awayId = null }
                            privacy -> PrivacyScreen(onBack = { privacy = false })
                            tab == 0 -> DraftsScreen(onOpen = { draftId = it }, onAway = { awayId = it }, onSetup = { tab = it })
                            tab == 1 -> ContactsScreen(contactSearch, { contactSearch = it }, contactChannel, { contactChannel = it }) { contactId = it }
                            tab == 2 -> AiScreen()
                            else -> SetupScreen(onPrivacy = { privacy = true })
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        MessageListenerService.reconnect(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestedDraft = intent.draftId()
        showDrafts = intent.getBooleanExtra(EXTRA_SHOW_DRAFTS, false)
    }

    private fun Intent.draftId() = getLongExtra(EXTRA_DRAFT, -1).takeIf { it >= 0 }

    companion object {
        const val EXTRA_DRAFT = "draft"
        const val EXTRA_SHOW_DRAFTS = "drafts"
        const val TAB_CONTACTS = 1
        const val TAB_AI = 2
        const val TAB_SETUP = 3
        private val TABS: List<Pair<String, ImageVector>> = listOf(
            "Drafts" to TwinIcons.Chats, "Contacts" to TwinIcons.People,
            "AI" to TwinIcons.Spark, "Setup" to Icons.Default.Settings,
        )
    }
}
