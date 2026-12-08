package dev.antomanc.kateki.core.ai.llm

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.reasonFor
import dev.antomanc.kateki.core.model.EstimationErrorReason
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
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
        assertThat(reasonFor(error.kind)).isEqualTo(EstimationErrorReason.TIMEOUT)
    }

    @Test
    fun `a connection that fails or cannot be opened in time is offline`() {
        for (cause in listOf(IOException("no route to host"), ConnectTimeoutException("connect timed out"))) {
            val error = failingWith(cause)

            assertThat(error.kind).isEqualTo(LlmException.Kind.NETWORK)
            assertThat(reasonFor(error.kind)).isEqualTo(EstimationErrorReason.OFFLINE)
        }
    }
}
