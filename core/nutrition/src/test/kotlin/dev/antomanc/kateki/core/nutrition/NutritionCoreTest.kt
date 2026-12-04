package dev.antomanc.kateki.core.nutrition

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import java.io.File

/** Runs against the committed asset, so a regenerated database is checked too. */
class NutritionCoreTest {
    private val core = NutritionCore({ File("../data/src/main/assets/nutrition_core.db").absolutePath })

    @After
    fun close() = core.close()

    private suspend fun search(
        query: String,
        diet: DietaryProfile = DietaryProfile.OMNIVORE,
        hint: WeightState? = null,
    ) = core.search(listOf(query), diet, hint).getValue(query)

    @Test
    fun `Italian names find curated staples first`() =
        runTest {
            val chickpeas = search("ceci lessati", DietaryProfile.VEGAN)

            assertThat(chickpeas.first().id).isEqualTo("cur_chickpeas_cooked")
            assertThat(chickpeas.first().source).isEqualTo(NutritionSource.CURATED)
            assertThat(chickpeas.first().yieldFactor).isNotNull()
        }

    @Test
    fun `diacritics and case do not matter`() =
        runTest {
            assertThat(search("CAFFÈ espresso").first().id).isEqualTo(search("caffe espresso").first().id)
        }

    @Test
    fun `the weight state hint picks the cooked or the raw form`() =
        runTest {
            assertThat(search("pasta di semola", hint = WeightState.COOKED).first().weightState).isEqualTo(WeightState.COOKED)
            assertThat(search("pasta di semola", hint = WeightState.RAW).first().weightState).isEqualTo(WeightState.RAW)
        }

    @Test
    fun `foods the diet rules out are flagged and ranked last, never removed`() =
        runTest {
            val results = search("yogurt", DietaryProfile.VEGAN)

            assertThat(results).isNotEmpty()
            assertThat(results.first().dietConflict).isFalse()
            assertThat(results.first().dietClass).isEqualTo(DietClass.PLANT)
            val conflicts = results.dropWhile { !it.dietConflict }
            assertThat(conflicts.all { it.dietConflict }).isTrue()
        }

    @Test
    fun `a food named explicitly still grounds against the profile`() =
        runTest {
            val milk = search("latte intero", DietaryProfile.VEGAN).first()

            assertThat(milk.nameIt).isEqualTo("Latte intero")
            assertThat(milk.dietConflict).isTrue()
        }

    @Test
    fun `several queries run at once and FTS syntax in user text is inert`() =
        runTest {
            val results = core.search(listOf("tofu affumicato", "\"pasta\" OR NEAR(", "zzzz"), DietaryProfile.VEGAN)

            assertThat(results.getValue("tofu affumicato").first().id).isEqualTo("cur_tofu_smoked")
            assertThat(results.getValue("\"pasta\" OR NEAR(")).isNotEmpty()
            assertThat(results.getValue("zzzz")).isEmpty()
        }

    @Test
    fun `at most the requested number of candidates per query`() =
        runTest {
            assertThat(core.search(listOf("beans"), DietaryProfile.OMNIVORE, limit = 3).getValue("beans")).hasSize(3)
        }

    @Test
    fun `finds a row by id`() =
        runTest {
            assertThat(core.find("cur_seitan")?.nameIt).isEqualTo("Seitan")
            assertThat(core.find("missing")).isNull()
        }
}
