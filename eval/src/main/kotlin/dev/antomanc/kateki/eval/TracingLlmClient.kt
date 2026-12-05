package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import java.io.File

/**
 * Appends every call of one meal to [file]: the message it answered (the meal, or the
 * candidates to match) and the provider's turn as it came back. For reading why a meal went
 * wrong; the eval writes these only when `KATEKI_EVAL_TRACE` names a folder.
 */
class TracingLlmClient(
    private val delegate: LlmClient,
    private val file: File,
) : LlmClient {
    override suspend fun complete(request: LlmRequest): LlmTurn {
        val turn = delegate.complete(request)
        val asked =
            when (val last = request.conversation.lastOrNull()) {
                is LlmMessage.User -> last.text + if (last.image != null) " [photo]" else ""
                is LlmMessage.ToolResults -> last.results.joinToString("\n") { it.content }
                is LlmMessage.Model, null -> ""
            }
        val lines =
            listOf(
                "=== ${request.system.lineSequence().first().take(HEADLINE)}",
                asked,
                "--- ${turn.stop} ${turn.usage}",
                turn.native.toString(),
                "",
            )
        file.appendText(lines.joinToString("\n", postfix = "\n"))
        return turn
    }

    override suspend fun models(): List<String> = delegate.models()

    private companion object {
        const val HEADLINE = 60
    }
}
