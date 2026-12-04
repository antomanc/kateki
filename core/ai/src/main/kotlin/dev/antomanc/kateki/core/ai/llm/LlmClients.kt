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
    ): LlmClient =
        when (config.provider) {
            AiProvider.ANTHROPIC -> AnthropicClient(http, apiKey.orEmpty(), config.model, config.baseUrl)

            AiProvider.GEMINI -> GeminiClient(http, apiKey.orEmpty(), config.model, config.baseUrl)

            AiProvider.OPENAI, AiProvider.OPENROUTER -> OpenAiCompatibleClient(http, apiKey, config.model, config.baseUrl)

            // Local runtimes rarely support strict JSON schemas: the prompt asks for JSON instead.
            AiProvider.CUSTOM -> OpenAiCompatibleClient(http, apiKey, config.model, config.baseUrl, structuredOutputs = false)
        }
}
