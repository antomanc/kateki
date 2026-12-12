package dev.antomanc.kateki.core.ai.llm

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.reasonFor
import dev.antomanc.kateki.core.model.EstimationErrorReason
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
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
    fun `a brief rate limit can recover once without resubmitting the meal`() =
        runBlocking {
            var attempts = 0
            val engine =
                MockEngine {
                    if (++attempts == 1) {
                        respond("{}", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "0"))
                    } else {
                        respond("""{"choices":[{"message":{"content":"ok"}}]}""")
                    }
                }
            llmHttpClient(engine).use { http ->
                val client = OpenAiCompatibleClient(http, null, "model", "https://example.test")
                val turn = client.complete(LlmRequest("test", listOf(LlmMessage.User("riso"))))
                assertThat(turn.text).isEqualTo("ok")
                assertThat(attempts).isEqualTo(2)
            }
        }

    @Test
    fun `rate limit retries are bounded and never ignore long server delays`() {
        for ((wait, expected) in listOf("0" to 2, "60" to 1, "invalid" to 1, null to 1)) {
            var attempts = 0
            val engine =
                MockEngine {
                    attempts++
                    val headers = if (wait == null) headersOf() else headersOf(HttpHeaders.RetryAfter, wait)
                    respond("{}", HttpStatusCode.TooManyRequests, headers)
                }
            llmHttpClient(engine).use { http ->
                val error =
                    assertThrows(LlmException::class.java) {
                        runBlocking { http.getJson("https://example.test/models", emptyMap()) }
                    }
                assertThat(error.kind).isEqualTo(LlmException.Kind.RATE_LIMIT)
                assertThat(attempts).isEqualTo(expected)
            }
        }
    }

    @Test
    fun `model discovery filters malformed rows and rejects a bogus catalogue`() {
        val provider =
            MockProvider(
                """{"data":[{},null,{"id":" a "},{"id":"a"},{"id":7},{"id":"b"}]}""",
                """{"data":"unavailable"}""",
                """{"models":[{"name":false}]}""",
            )
        val client = OpenAiCompatibleClient(provider.http, null, "model", "https://example.test")
        assertThat(runBlocking { client.models() }).containsExactly("a", "b").inOrder()
        for (adapter in listOf(client, GeminiClient(provider.http, "key", "model"))) {
            val error = assertThrows(LlmException::class.java) { runBlocking { adapter.models() } }
            assertThat(error.kind).isEqualTo(LlmException.Kind.MALFORMED)
        }
    }

    @Test
    fun `a malformed success envelope becomes a provider failure across adapters`() {
        val body = """{"choices":{},"steps":{},"content":{}}"""
        llmHttpClient(MockEngine { respond(body) }).use { http ->
            val clients =
                listOf(
                    OpenAiCompatibleClient(http, null, "model", "https://example.test"),
                    GeminiClient(http, "key", "model", "https://example.test"),
                    AnthropicClient(http, "key", "model", "https://example.test"),
                )
            for (client in clients) {
                val error =
                    assertThrows(LlmException::class.java) {
                        runBlocking { client.complete(LlmRequest("test", listOf(LlmMessage.User("riso")))) }
                    }
                assertThat(error.kind).isEqualTo(LlmException.Kind.MALFORMED)
            }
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
