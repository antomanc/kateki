package dev.antomanc.kateki.eval

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.AiProvider
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class EvalArgsTest {
    @Test
    fun `native providers default to the current models without forcing a fast model`() {
        val gemini = EvalArgs.parse(arrayOf("--provider=gemini"))
        val openAi = EvalArgs.parse(arrayOf("--provider=openai"))

        assertThat(gemini.config.model).isEqualTo("gemini-4-hydrogen")
        assertThat(openAi.config.model).isEqualTo("gpt-6-luna")
        assertThat(gemini.config.fastModel).isNull()
        assertThat(openAi.config.fastModel).isNull()
    }

    @Test
    fun `flags are parsed with defaults`() {
        val args = EvalArgs.parse(arrayOf("--provider=anthropic", "--price-in=5", "--price-out=25", "--only=a, b"))

        assertThat(args.config.provider).isEqualTo(AiProvider.ANTHROPIC)
        assertThat(args.config.model).isEqualTo(AiProvider.ANTHROPIC.suggestedModel)
        assertThat(args.goldens).containsExactly(EvalArgs.DEFAULT_GOLDEN)
        assertThat(args.split).isEqualTo(Split.ALL)
        assertThat(args.repeat).isEqualTo(1)
        assertThat(args.prices).isEqualTo(Prices(5.0, 25.0, 5.0))
        assertThat(args.only).containsExactly("a", "b")
    }

    @Test
    fun `incomplete or unknown flags are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=openrouter")) }
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=custom", "--model=m")) }
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=gemini", "--price-in=1")) }
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=gemini", "--key=x")) }
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=gemini", "--repeat=0")) }
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=gemini", "--split=train")) }
    }

    @Test
    fun `a fast model comes with its own prices`() {
        val args =
            EvalArgs.parse(
                arrayOf(
                    "--provider=anthropic",
                    "--model=claude-opus-5-5",
                    "--fast-model=claude-haiku-5-5",
                    "--fast-price-in=1",
                    "--fast-price-out=5",
                ),
            )

        assertThat(args.config.fastModel).isEqualTo("claude-haiku-5-5")
        assertThat(args.fastPrices).isEqualTo(Prices(1.0, 5.0, 1.0))
        assertThat(EvalArgs.parse(arrayOf("--provider=anthropic")).config.fastModel).isNull()
        assertThrows(IllegalArgumentException::class.java) {
            EvalArgs.parse(arrayOf("--provider=gemini", "--fast-price-in=1", "--fast-price-out=1"))
        }
        assertThrows(IllegalArgumentException::class.java) { EvalArgs.parse(arrayOf("--provider=openai", "--model=m", "--fast-model=m")) }
    }

    @Test
    fun `the Kateki variable wins over the provider's`() {
        val env = mapOf("OPENROUTER_API_KEY" to "provider", "KATEKI_API_KEY" to "kateki")

        assertThat(EvalArgs.apiKey(AiProvider.OPENROUTER, env)).isEqualTo("kateki")
        assertThat(EvalArgs.apiKey(AiProvider.OPENROUTER, env - "KATEKI_API_KEY")).isEqualTo("provider")
        assertThat(EvalArgs.apiKey(AiProvider.ANTHROPIC, env - "KATEKI_API_KEY")).isNull()
    }

    @Test
    fun `sets, split, sample and repeat are parsed`() {
        val args = EvalArgs.parse(arrayOf("--provider=gemini", "--golden=a.json, b.json", "--split=holdout", "--sample=20", "--repeat=3"))

        assertThat(args.goldens).containsExactly("a.json", "b.json").inOrder()
        assertThat(args.split).isEqualTo(Split.HOLDOUT)
        assertThat(args.sample).isEqualTo(20)
        assertThat(args.repeat).isEqualTo(3)
    }

    @Test
    fun `the example golden set parses`() {
        val set = Golden.load(File("golden_meals.example.json"))

        assertThat(set.meals).hasSize(3)
        assertThat(set.about).startsWith("EXAMPLE ONLY")
    }
}
