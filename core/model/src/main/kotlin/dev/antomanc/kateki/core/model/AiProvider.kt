package dev.antomanc.kateki.core.model

import java.net.URI
import java.net.URISyntaxException

/**
 * The AI providers a user can bring a key for (SPEC §3.4). [defaultBaseUrl] is null only for a
 * custom endpoint, which the user types; [suggestedModel] pre-fills the model field and is null
 * where model names change too often to guess (the picker lists what the key can use).
 */
enum class AiProvider(
    val defaultBaseUrl: String?,
    val suggestedModel: String?,
    val needsKey: Boolean,
) {
    ANTHROPIC("https://api.anthropic.com", "claude-opus-5-5", needsKey = true),
    GEMINI("https://generativelanguage.googleapis.com", "gemini-4-hydrogen", needsKey = true),
    OPENAI("https://api.openai.com/v1", "gpt-6-luna", needsKey = true),
    OPENROUTER("https://openrouter.ai/api/v1", null, needsKey = true),

    /** Any OpenAI-compatible server, self-hosted bridges and local runtimes included. */
    CUSTOM(null, null, needsKey = false),
}

/**
 * Which provider and model estimate meals. The API key is not here: it lives in the key store.
 * [fastModel], when set, accelerates text-only estimates and refinements while keeping [model]
 * for photos and multimodal inputs (System 1 / System 2 split).
 */
data class AiConfig(
    val provider: AiProvider,
    val model: String,
    val baseUrl: String = provider.defaultBaseUrl.orEmpty(),
    val fastModel: String? = null,
) {
    val isComplete: Boolean get() = model.isNotBlank() && validServer(baseUrl)

    companion object {
        /** A base for appending /models and /chat/completions, including a keyless LAN host. */
        fun validServer(value: String): Boolean {
            val uri =
                try {
                    URI(value)
                } catch (_: URISyntaxException) {
                    return false
                }
            return uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
                (uri.port == -1 || uri.port in 1..MAX_PORT)
        }

        private const val MAX_PORT = 65535
    }
}
