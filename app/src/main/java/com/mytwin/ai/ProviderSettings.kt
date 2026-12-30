package com.mytwin.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI

enum class ProviderId(
    val label: String, val company: String, val defaultModel: String, val baseUrl: String?,
    /** Whether the server can enforce a JSON schema, or only promises some JSON. */
    val takesSchema: Boolean = true,
    /** Set for models that otherwise think at length, which is slow for a short reply. */
    val effort: String? = null,
) {
    CLAUDE("Claude", "Anthropic", ClaudeProvider.DEFAULT_MODEL, null),
    OPENAI("OpenAI", "OpenAI", "", "https://api.openai.com/v1"),
    GEMINI("Gemini", "Google", "", "https://generativelanguage.googleapis.com/v1beta/openai"),
    DEEPSEEK("DeepSeek", "DeepSeek", "deepseek-flash", "https://api.deepseek.com", takesSchema = false, effort = "low"),
    GROK("Grok", "SpaceXSI (xAI)", "grok-4.7", "https://api.grok.com/v1", effort = "low"),
    CUSTOM("Custom server", "the server you enter", "", null),
}

data class ProviderConfig(val id: ProviderId, val hasKey: Boolean, val model: String, val url: String) {
    val isReady: Boolean
        get() = model.isNotBlank() && if (id == ProviderId.CUSTOM) url.isNotBlank() else hasKey
}

data class ProviderState(val active: ProviderId?, val configs: Map<ProviderId, ProviderConfig>)

/**
 * Provider setup. Exactly one value says which provider is active, so two can never be. API keys
 * are stored encrypted and never shown again.
 */
class ProviderSettings(private val prefs: SharedPreferences, private val vault: KeyVault) {

    private val _state = MutableStateFlow(read())
    val state = _state.asStateFlow()

    /** An empty [key] keeps the saved one. */
    fun save(id: ProviderId, key: String, model: String, url: String) {
        if (id == ProviderId.CUSTOM && url.isNotBlank()) checkCustomUrl(url.trim())
        prefs.edit {
            if (key.isNotBlank()) putString("${id.name}.key", vault.encrypt(key.trim()))
            putString("${id.name}.model", model.trim())
            putString("${id.name}.url", url.trim().trimEnd('/'))
        }
        deactivateIfIncomplete()
    }

    fun removeKey(id: ProviderId) {
        prefs.edit { remove("${id.name}.key") }
        deactivateIfIncomplete()
    }

    fun activate(id: ProviderId) {
        check(read().configs.getValue(id).isReady) { "${id.label} isn't set up yet" }
        prefs.edit { putString(ACTIVE, id.name) }
        _state.value = read()
    }

    fun deactivate() {
        prefs.edit { remove(ACTIVE) }
        _state.value = read()
    }

    fun active(): AiProvider = provider(
        read().active ?: throw AiException(AiException.Kind.NOT_SET_UP, "Choose an AI provider in the AI tab first."),
    )

    fun provider(id: ProviderId): AiProvider {
        val config = read().configs.getValue(id)
        if (!config.isReady) throw AiException(AiException.Kind.NOT_SET_UP, "${id.label} isn't fully set up yet.")
        val key = prefs.getString("${id.name}.key", null)?.let {
            vault.decrypt(it) ?: throw AiException(AiException.Kind.BAD_KEY, "The saved ${id.label} key can't be read. Enter it again.")
        }
        return when (id) {
            ProviderId.CLAUDE -> ClaudeProvider(key!!, config.model)
            else -> OpenAiCompatibleProvider(id.label, id.baseUrl ?: config.url, key, config.model, id.takesSchema, id.effort)
        }
    }

    fun clear() {
        prefs.edit { clear() }
        _state.value = read()
    }

    private fun deactivateIfIncomplete() {
        val now = read()
        if (now.active != null && !now.configs.getValue(now.active).isReady) deactivate() else _state.value = now
    }

    private fun read() = ProviderState(
        active = prefs.getString(ACTIVE, null)?.let { name -> ProviderId.entries.firstOrNull { it.name == name } },
        configs = ProviderId.entries.associateWith {
            ProviderConfig(
                it, prefs.contains("${it.name}.key"),
                prefs.getString("${it.name}.model", null)?.ifBlank { null } ?: it.defaultModel,
                prefs.getString("${it.name}.url", null).orEmpty(),
            )
        },
    )

    companion object {
        private const val ACTIVE = "active"

        fun create(context: Context, name: String = "providers") =
            ProviderSettings(context.getSharedPreferences(name, Context.MODE_PRIVATE), AndroidKeyVault())

        /** Chats must not cross the internet unencrypted: plain http is for the home network only. */
        fun checkCustomUrl(url: String) {
            val uri = runCatching { URI(url) }.getOrNull()
            val host = uri?.host ?: throw IllegalArgumentException("Enter a full address, such as http://192.168.1.10:11434/v1")
            when (uri.scheme?.lowercase()) {
                "https" -> Unit
                "http" -> require(isPrivateHost(host)) { "Use https for servers outside your home network." }
                else -> throw IllegalArgumentException("The address must start with http:// or https://")
            }
        }

        private fun isPrivateHost(host: String): Boolean {
            if (host == "localhost" || host.endsWith(".local")) return true
            val p = host.split(".").map { it.toIntOrNull() ?: return false }
            if (p.size != 4 || p.any { it !in 0..255 }) return false
            return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31)
        }
    }
}
