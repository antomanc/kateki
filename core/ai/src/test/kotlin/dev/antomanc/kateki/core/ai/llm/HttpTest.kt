package dev.antomanc.kateki.core.ai.llm

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.reasonFor
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.network.sockets.SocketTimeoutException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class HttpTest {
    private fun failingWith(error: Throwable): LlmException {
        val http = llmHttpClient(MockEngine { throw error })
        val client = OpenAiCompatibleClient(http, "key", "some-model", "https://openrouter.ai/api/v1")
        return assertThrows(LlmException::class.java) {
            runBlocking { client.complete(LlmRequest("system", listOf(LlmMessage.User("riso")))) }
        }
    }

    @Test
    fun `a provider that stops answering is a timeout, which the offline queue does not retry`() {
        val error = failingWith(SocketTimeoutException("read timed out"))

        assertThat(error.kind).isEqualTo(LlmException.Kind.TIMEOUT)
        assertThat(reasonFor(error.kind)).isEqualTo(EstimationException.Reason.TIMEOUT)
    }

    @Test
    fun `a connection that fails is offline`() {
        val error = failingWith(IOException("no route to host"))

        assertThat(error.kind).isEqualTo(LlmException.Kind.NETWORK)
        assertThat(reasonFor(error.kind)).isEqualTo(EstimationException.Reason.OFFLINE)
    }
}
