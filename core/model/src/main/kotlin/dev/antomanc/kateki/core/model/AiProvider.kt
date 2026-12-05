package dev.antomanc.kateki.core.model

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
    GEMINI("https://generativelanguage.googleapis.com", "gemini-3.8-flash", needsKey = true),
    OPENAI("https://api.openai.com/v1", null, needsKey = true),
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
    val isComplete: Boolean get() = model.isNotBlank() && baseUrl.isNotBlank()
}
