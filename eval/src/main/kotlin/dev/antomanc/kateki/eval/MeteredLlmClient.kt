package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.ai.llm.TokenUsage

/**
 * Sums the tokens of every turn of one estimate. [usage] is null as soon as one turn came back
 * without a count: a partial sum would understate the cost.
 */
class MeteredLlmClient(
    private val delegate: LlmClient,
) : LlmClient {
    var turns = 0
        private set
    private var total: TokenUsage? = TokenUsage(0, 0)

    val usage: TokenUsage? get() = total.takeIf { turns > 0 }

    override suspend fun complete(request: LlmRequest): LlmTurn {
        val turn = delegate.complete(request)
        turns++
        total = turn.usage?.let { used -> total?.plus(used) }
        return turn
    }

    override suspend fun models(): List<String> = delegate.models()
}
