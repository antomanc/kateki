package dev.antomanc.kateki.eval

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.AiProvider
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class EvalArgsTest {
    @Test
    fun `flags are parsed with defaults`() {
        val args = EvalArgs.parse(arrayOf("--provider=anthropic", "--price-in=5", "--price-out=25", "--only=a, b"))

        assertThat(args.config.provider).isEqualTo(AiProvider.ANTHROPIC)
        assertThat(args.config.model).isEqualTo(AiProvider.ANTHROPIC.suggestedModel)
        assertThat(args.golden).isEqualTo(EvalArgs.DEFAULT_GOLDEN)
        assertThat(args.prices).isEqualTo(Prices(5.0, 25.0, 5.0))
        assertThat(args.only).containsExactly("a", "b")
    }

    @Test
    fun `incomplete or unknown flags are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=openai")) }
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=custom", "--model=m")) }
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=gemini", "--price-in=1")) }
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=gemini", "--key=x")) }
    }

    @Test
    fun `the Kateki variable wins over the provider's`() {
        val env = mapOf("OPENROUTER_API_KEY" to "provider", "KATEKI_API_KEY" to "kateki")

        assertThat(EvalArgs.apiKey(AiProvider.OPENROUTER, env)).isEqualTo("kateki")
        assertThat(EvalArgs.apiKey(AiProvider.OPENROUTER, env - "KATEKI_API_KEY")).isEqualTo("provider")
        assertThat(EvalArgs.apiKey(AiProvider.ANTHROPIC, env - "KATEKI_API_KEY")).isNull()
    }

    @Test
    fun `the example golden set parses`() {
        val set = Golden.load(File("golden_meals.example.json"))

        assertThat(set.meals).hasSize(3)
        assertThat(set.about).startsWith("EXAMPLE ONLY")
    }
}
