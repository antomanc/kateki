package dev.antomanc.kateki.core.nutrition

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.MacroFocus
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
    fun `mixed cached and uncached queries keep order, portion state, diet, limits and nutrients`() =
        runTest {
            val cooked = search("pasta di semola", hint = WeightState.COOKED)
            val queries = listOf("ceci lessati", "PASTA DI SEMOLA", "pasta di semola")
            val mixed = core.search(queries, DietaryProfile.OMNIVORE, WeightState.COOKED)
            assertThat(mixed.keys.toList()).isEqualTo(queries)
            assertThat(mixed.getValue(queries[1])).isEqualTo(cooked)
            assertThat(mixed.getValue(queries[2])).isEqualTo(cooked)
            assertThat(
                mixed
                    .getValue(queries[0])
                    .first()
                    .micronutrientsPer100g
                    .isEmpty(),
            ).isFalse()
            assertThat(search(queries[2], hint = WeightState.RAW).first().weightState).isEqualTo(WeightState.RAW)
            assertThat(core.search(queries, DietaryProfile.OMNIVORE, WeightState.COOKED, 1).getValue(queries[2])).hasSize(1)
            assertThat(search("chicken").first().dietConflict).isFalse()
            assertThat(search("chicken", DietaryProfile.VEGAN).any { it.dietConflict }).isTrue()
        }

    @Test
    fun `Italian names find curated staples first`() =
        runTest {
            val chickpeas = search("ceci lessati", DietaryProfile.VEGAN)

            assertThat(chickpeas.first().id).isEqualTo("cur_chickpeas_cooked")
            assertThat(chickpeas.first().source).isEqualTo(NutritionSource.CURATED)
            assertThat(chickpeas.first().yieldFactor).isNotNull()
        }

    @Test
    fun `vegan staples ground by their Italian and English names`() =
        runTest {
            val expected =
                mapOf(
                    "pasta di lenticchie rosse" to "cur_red_lentil_pasta_dry",
                    "red lentil pasta" to "cur_red_lentil_pasta_dry",
                    "pasta di ceci" to "cur_chickpea_pasta_dry",
                    "formaggio vegetale" to "cur_plant_cheese_mozzarella_style",
                    "burger vegetale" to "cur_plant_burger_pea",
                    "lupini" to "usda_172424",
                    "farina di ceci" to "usda_174288",
                )
            expected.forEach { (query, id) ->
                assertThat(search(query, DietaryProfile.VEGAN).first().id).isEqualTo(id)
            }
            // Plain rice cakes are a plant food whatever their category says; the burger is weighed raw.
            assertThat(checkNotNull(core.find("usda_170250")).dietClass).isEqualTo(DietClass.PLANT)
            assertThat(checkNotNull(core.find("cur_plant_burger_pea")).weightState).isEqualTo(WeightState.RAW)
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

    @Test
    fun `vegan protein staples are plant foods dense in protein`() =
        runTest {
            val staples = core.staples(DietaryProfile.VEGAN, MacroFocus.PROTEIN)

            assertThat(staples.size).isAtMost(40)
            assertThat(staples.all { it.dietClass == DietClass.PLANT }).isTrue()
            assertThat(staples.map { it.id })
                .containsAtLeast("cur_seitan", "cur_tofu_plain", "cur_tempeh", "cur_pea_protein", "cur_lentils_cooked")
            assertThat(staples.first { it.id == "cur_tofu_plain" }.micronutrientsPer100g.isEmpty()).isFalse()
        }

    @Test
    fun `omnivore protein staples are eaten as they are`() =
        runTest {
            val ids = core.staples(DietaryProfile.OMNIVORE, MacroFocus.PROTEIN).map { it.id }

            // Chicken breast, canned tuna, hard-boiled egg, Greek yogurt.
            assertThat(ids).containsAtLeast("usda_171477", "usda_334194", "usda_173424", "usda_330137")
            // Raw minced turkey and raw cod are weighed before cooking, not eaten as they are.
            assertThat(ids).containsNoneOf("usda_171505", "usda_171955")
        }

    @Test
    fun `carb and fat staples leave out sugar, oils and condiments`() =
        runTest {
            val carbs = core.staples(DietaryProfile.VEGETARIAN, MacroFocus.CARBS)
            val fat = core.staples(DietaryProfile.VEGETARIAN, MacroFocus.FAT)

            assertThat(carbs.map { it.category }).containsNoneOf("Sweets", "Beverages")
            assertThat(carbs.map { it.id }).doesNotContain("usda_167746")
            assertThat(fat.map { it.category }).doesNotContain("Fats and Oils")
            assertThat(fat.map { it.id }).contains("usda_170567")
        }

    @Test
    fun `category browse fallback returns legumes for broad, modified, and accented queries`() =
        runTest {
            val itResults = core.search(listOf("legumi"), DietaryProfile.VEGAN, limit = 16).getValue("legumi")
            val itCooked = core.search(listOf("legumi cotti"), DietaryProfile.VEGAN, limit = 16).getValue("legumi cotti")
            val frResults = core.search(listOf("légumineuses"), DietaryProfile.OMNIVORE, limit = 16).getValue("légumineuses")

            assertThat(itResults).isNotEmpty()
            assertThat(itResults.all { it.dietClass == DietClass.PLANT }).isTrue()
            assertThat(itResults.any { it.category.contains("Legume", ignoreCase = true) }).isTrue()
            assertThat(itCooked).isNotEmpty()
            assertThat(itCooked.any { it.category.contains("Legume", ignoreCase = true) }).isTrue()
            assertThat(frResults).isNotEmpty()
        }
}
