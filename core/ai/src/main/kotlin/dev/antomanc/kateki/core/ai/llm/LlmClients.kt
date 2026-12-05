package dev.antomanc.kateki.core.ai.llm

import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import io.ktor.client.HttpClient

/** Builds the adapter for a provider configuration. */
object LlmClients {
    fun create(
        config: AiConfig,
        apiKey: String?,
        http: HttpClient,
        model: String = config.model,
    ): LlmClient =
        when (config.provider) {
            AiProvider.ANTHROPIC -> AnthropicClient(http, apiKey.orEmpty(), model, config.baseUrl)

            AiProvider.GEMINI -> GeminiClient(http, apiKey.orEmpty(), model, config.baseUrl)

            AiProvider.OPENAI, AiProvider.OPENROUTER -> OpenAiCompatibleClient(http, apiKey, model, config.baseUrl)

            // Local runtimes rarely support strict JSON schemas: the prompt asks for JSON instead.
            AiProvider.CUSTOM -> OpenAiCompatibleClient(http, apiKey, model, config.baseUrl, structuredOutputs = false)
        }

    /** Optional System 1 fast client when the user configured a distinct text-only accelerator model. */
    fun createFast(
        config: AiConfig,
        apiKey: String?,
        http: HttpClient,
    ): LlmClient? {
        val fast = config.fastModel?.trim()?.takeIf { it.isNotEmpty() && it != config.model } ?: return null
        return create(config, apiKey, http, model = fast)
    }
}
