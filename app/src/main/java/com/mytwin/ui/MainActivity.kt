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
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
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
import com.mytwin.capture.MessageListenerService

class MainActivity : ComponentActivity() {
    /** Set when a draft notification was tapped. */
    private var requestedDraft by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) requestedDraft = intent.draftId()
        setContent {
            MyTwinTheme {
                var tab by rememberSaveable { mutableIntStateOf(0) }
                var draftId by rememberSaveable { mutableStateOf<Long?>(null) }
                var contactId by rememberSaveable { mutableStateOf<Long?>(null) }
                requestedDraft?.let { draftId = it; contactId = null; tab = 0; requestedDraft = null }
                BackHandler(draftId != null || contactId != null) { if (draftId != null) draftId = null else contactId = null }

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            TABS.forEachIndexed { i, (label, icon) ->
                                NavigationBarItem(
                                    selected = tab == i,
                                    onClick = { tab = i; draftId = null; contactId = null },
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
                        when {
                            draft != null -> DraftEditor(draft) { draftId = null }
                            contact != null -> ContactScreen(contact) { contactId = null }
                            tab == 0 -> DraftsScreen(onOpen = { draftId = it }, onSetup = { tab = it })
                            tab == 1 -> ContactsScreen { contactId = it }
                            tab == 2 -> AiScreen()
                            else -> SetupScreen()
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
    }

    private fun Intent.draftId() = getLongExtra(EXTRA_DRAFT, -1).takeIf { it >= 0 }

    companion object {
        const val EXTRA_DRAFT = "draft"
        const val TAB_CONTACTS = 1
        const val TAB_AI = 2
        const val TAB_SETUP = 3
        private val TABS: List<Pair<String, ImageVector>> = listOf(
            "Drafts" to Icons.Default.Email, "Contacts" to Icons.Default.Person,
            "AI" to Icons.Default.Star, "Setup" to Icons.Default.Settings,
        )
    }
}
