package com.mytwin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytwin.ai.AiException
import com.mytwin.ai.ProviderConfig
import com.mytwin.ai.ProviderId
import com.mytwin.ai.testConnection
import kotlinx.coroutines.launch

@Composable
fun AiScreen() {
    val graph = graph()
    val state by graph.providers.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(state.active) }
    var confirm by remember { mutableStateOf<ProviderId?>(null) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("AI provider", style = MaterialTheme.typography.headlineSmall)
        Hint("One provider is active at a time. If it fails, MyTwin shows the error and never switches to another by itself.")
        ProviderId.entries.forEach { id ->
            val config = state.configs.getValue(id)
            Section(id.label) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // The label selects the provider too, not just the small circle.
                    Row(
                        Modifier.weight(1f).heightIn(min = 48.dp).selectable(
                            state.active == id, enabled = config.isReady && state.active != id, role = Role.RadioButton,
                        ) { confirm = id },
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        RadioButton(state.active == id, null, enabled = config.isReady)
                        Text(when { state.active == id -> "Active"; config.isReady -> "Ready. Tap to use."; else -> "Not set up" })
                    }
                    TextButton({ open = if (open == id) null else id }) { Text(if (open == id) "Close" else "Set up") }
                }
                if (open == id) ProviderForm(config)
            }
        }
        if (state.active != null) TextButton(graph.providers::deactivate) { Text("Turn off AI drafting") }
    }
    confirm?.let { id ->
        Confirm(
            "Use ${id.label}?",
            "For contacts you switched on, new messages, recent conversation, samples of your past replies and your notes will be sent to ${id.company}." +
                (state.active?.let { " ${it.label} will no longer be used." } ?: ""),
            "Use ${id.label}", { graph.providers.activate(id); confirm = null }, { confirm = null },
        )
    }
}

@Composable
private fun ProviderForm(config: ProviderConfig) {
    val providers = graph().providers
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(config.model) }
    var url by remember { mutableStateOf(config.url) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    when (config.id) {
        ProviderId.CLAUDE -> Hint("Create a key at platform.claude.com. Claude Opus 5.6 requires Anthropic to keep requests for 30 days.")
        ProviderId.OPENAI -> Hint("Create a key at platform.openai.com and enter the model you want to use.")
        ProviderId.GEMINI -> Hint("Create a key at aistudio.google.com and enter the model you want to use.")
        ProviderId.DEEPSEEK -> Hint(
            "Create a key at platform.deepseek.com. deepseek-v4-pro is the stronger, more expensive model. " +
                "DeepSeek's privacy policy says it stores data in China and may use it to train its models.",
        )
        ProviderId.GROK -> Hint(
            "Create a key at console.x.ai. grok-4.3 costs less than grok-4.7. Requests are kept for 30 days.",
        )
        ProviderId.CUSTOM -> Hint("Any server with an OpenAI-compatible address, such as Ollama on your PC: http://192.168.1.10:11434/v1")
    }
    if (config.id == ProviderId.CUSTOM) {
        OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Address") })
    }
    OutlinedTextField(
        key, { key = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(if (config.hasKey) "API key (saved)" else if (config.id == ProviderId.CUSTOM) "API key (optional)" else "API key") },
        visualTransformation = PasswordVisualTransformation(),
    )
    OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Model") })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !busy, onClick = {
            try {
                providers.save(config.id, key, model, url)
            } catch (e: IllegalArgumentException) {
                status = e.message
                return@Button
            }
            key = ""
            busy = true
            status = "Testing with a made-up message..."
            scope.launch {
                status = try {
                    "It works. Sample draft: ${providers.provider(config.id).testConnection().draft}"
                } catch (e: AiException) {
                    e.message
                }
                busy = false
            }
        }) { Text("Save and test") }
        if (config.hasKey) TextButton({ providers.removeKey(config.id); status = "Key removed." }) { Text("Remove key") }
    }
    status?.let { Text(it) }
}
