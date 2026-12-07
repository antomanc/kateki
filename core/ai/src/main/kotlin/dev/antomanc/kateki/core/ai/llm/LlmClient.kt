package dev.antomanc.kateki.core.ai.llm

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * One chat-model provider behind the engine. Adapters translate this provider-neutral shape to
 * their wire format and back; nothing outside `core:ai` sees a provider's JSON.
 */
interface LlmClient {
    /** One model turn: either tool calls to run, or the final text. */
    suspend fun complete(request: LlmRequest): LlmTurn

    /** Model ids the key can use, for the settings picker. */
    suspend fun models(): List<String>
}

/**
 * [conversation] starts with the user's message and alternates model turns with the tool results
 * they asked for. [tools] stay declared on every request (providers require it once tool calls
 * are in the history); [toolsEnabled] false makes the model answer without calling them.
 * [outputSchema], when set, constrains the final text to that JSON schema. [effort] asks for less
 * reasoning on a simple step; adapters apply it where the model accepts it and ignore it elsewhere.
 */
data class LlmRequest(
    val system: String,
    val conversation: List<LlmMessage>,
    val tools: List<ToolSpec> = emptyList(),
    val toolsEnabled: Boolean = true,
    val outputSchema: JsonObject? = null,
    val maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
    val effort: Effort = Effort.DEFAULT,
) {
    companion object {
        const val DEFAULT_MAX_OUTPUT_TOKENS = 16_000
    }
}

/** How much a reasoning model should think: its own default, or as little as it allows. */
enum class Effort { DEFAULT, LOW }

sealed interface LlmMessage {
    data class User(
        val text: String,
        val image: ImageInput? = null,
    ) : LlmMessage

    /** A model turn sent back as the provider returned it, reasoning and signatures included. */
    data class Model(
        val turn: LlmTurn,
    ) : LlmMessage

    data class ToolResults(
        val results: List<ToolResult>,
    ) : LlmMessage
}

/** An image already encoded for the wire. */
class ImageInput(
    val mimeType: String,
    val base64: String,
)

/** A function the model may call; [parameters] is a JSON schema with closed objects. */
data class ToolSpec(
    val name: String,
    val description: String,
    val parameters: JsonObject,
)

data class ToolCall(
    val id: String,
    val name: String,
    val arguments: JsonObject,
)

data class ToolResult(
    val callId: String,
    val name: String,
    val content: String,
    val isError: Boolean = false,
)

/**
 * What the model returned. [native] is the provider's own representation of the turn, echoed
 * unchanged when the conversation continues.
 */
data class LlmTurn(
    val text: String,
    val toolCalls: List<ToolCall>,
    val stop: StopReason,
    val native: JsonElement,
    /** Billed tokens, when the provider reports them in a known shape. */
    val usage: TokenUsage? = null,
)

/** Tokens of one call. [input] excludes [cachedInput], which providers bill at a lower rate. */
data class TokenUsage(
    val input: Long,
    val output: Long,
    val cachedInput: Long = 0,
) {
    operator fun plus(other: TokenUsage) = TokenUsage(input + other.input, output + other.output, cachedInput + other.cachedInput)
}

enum class StopReason { DONE, TOOL_CALLS, TRUNCATED, REFUSED }

/** A provider call failed; [kind] decides what the user is told. Never carries keys or prompts. */
class LlmException(
    val kind: Kind,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    enum class Kind { AUTH, RATE_LIMIT, BAD_REQUEST, SERVER, NETWORK, TIMEOUT, MALFORMED }
}
