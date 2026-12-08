package dev.antomanc.kateki.core.ai

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionLabel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test

class ConfiguredLabelExtractorTest {
    private val claude = AiSetup(AiConfig(AiProvider.ANTHROPIC, "claude-opus-5-5"), "sk-test")
    private var setup: AiSetup? = claude
    private val built = mutableListOf<AiSetup>()
    private val extractor =
        ConfiguredLabelExtractor({ setup }) { chosen ->
            built += chosen
            NutritionLabelExtractor {
                NutritionLabel(chosen.config.model, null, Nutrients(1.0, 0.0, 0.0, 0.0), Micronutrients(), null, DietClass.PLANT)
            }
        }

    @Test
    fun `the extractor follows the setup and is built once per setup`() =
        runTest {
            extractor.extract("a")
            assertThat(extractor.extract("b").name).isEqualTo("claude-opus-5-5")
            assertThat(built).hasSize(1)
        }

    @Test
    fun `without a provider or key the label is not read`() {
        setup = claude.copy(apiKey = null)
        val error = assertThrows(EstimationException::class.java) { runBlocking { extractor.extract("a") } }

        assertThat(error.reason).isEqualTo(EstimationErrorReason.NOT_CONFIGURED)
        assertThat(built).isEmpty()
    }
}
