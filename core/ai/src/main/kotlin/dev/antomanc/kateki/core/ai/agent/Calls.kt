package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmException
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.ai.llm.StopReason
import dev.antomanc.kateki.core.ai.reasonFor
import dev.antomanc.kateki.core.model.EstimationErrorReason

/** One model call whose answer is usable: provider failures, refusals and cut-off answers become [EstimationException]. */
internal suspend fun complete(
    client: LlmClient,
    request: LlmRequest,
): LlmTurn {
    val turn =
        try {
            client.complete(request)
        } catch (e: LlmException) {
            throw EstimationException(e.message ?: "Provider error", reasonFor(e.kind), e)
        }
    val problem =
        when (turn.stop) {
            StopReason.REFUSED -> "The provider declined the request"
            StopReason.TRUNCATED -> "The answer was cut short"
            StopReason.DONE, StopReason.TOOL_CALLS -> null
        }
    if (problem != null) throw EstimationException(problem, EstimationErrorReason.PROVIDER)
    return turn
}
