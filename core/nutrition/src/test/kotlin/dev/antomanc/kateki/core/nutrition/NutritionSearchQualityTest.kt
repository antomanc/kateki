package dev.antomanc.kateki.core.nutrition

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import java.io.File

class NutritionSearchQualityTest {
    private val core = NutritionCore({ File("../data/src/main/assets/nutrition_core.db").absolutePath })

    @After
    fun close() = core.close()

    @Test
    fun `Italian aliases resolve to the original row and cooked state`() =
        runTest {
            val queries = listOf("cocomero", "rughetta", "soia verde", "cuscus cotto", "granulare di soia")
            val hits = core.search(queries, DietaryProfile.VEGAN)
            assertThat(hits.getValue("cocomero").first().id).isEqualTo("usda_167765")
            assertThat(hits.getValue("rughetta").first().nameIt).isEqualTo("Rucola")
            assertThat(hits.getValue("soia verde").first().id).isEqualTo("cur_edamame")
            assertThat(hits.getValue("cuscus cotto").first().weightState).isEqualTo(WeightState.COOKED)
            assertThat(hits.getValue("granulare di soia").first().id).isEqualTo("cur_textured_soy")
        }

    @Test
    fun `translated labels do not promote new staples or replace English source names`() =
        runTest {
            val food = checkNotNull(core.find("usda_2747665"))
            assertThat(food.nameEn).isEqualTo("Radishes, red, raw")
            assertThat(food.nameIt?.lowercase()).contains("ravanell")
            assertThat(food.translated).isTrue()
            assertThat(checkNotNull(core.find("usda_167765")).translated).isFalse()
            val found = core.search(listOf("ravanelli rossi"), DietaryProfile.VEGAN).getValue("ravanelli rossi")
            assertThat(found).contains(food)
        }

    @Test
    fun `interactive spelling corrects only unambiguous misses and leaves grounding unchanged`() =
        runTest {
            assertThat(core.spellingSuggestion("mandrole")).isEqualTo("mandorle")
            assertThat(core.spellingSuggestion("mandorlx")).isNull()
            assertThat(core.spellingSuggestion("pollo")).isNull()
            assertThat(core.spellingSuggestion("mandorl")).isNull()
            assertThat(core.search(listOf("mandrole"), DietaryProfile.OMNIVORE).getValue("mandrole")).isEmpty()
        }

    @Test
    fun `Italian culinary shorthands resolve to the expected staples`() =
        runTest {
            val evo = core.search(listOf("olio evo"), DietaryProfile.OMNIVORE).getValue("olio evo")
            val soyMilk = core.search(listOf("latte di soia"), DietaryProfile.VEGAN).getValue("latte di soia")
            val oats = core.search(listOf("fiocchi d'avena"), DietaryProfile.VEGAN).getValue("fiocchi d'avena")

            assertThat(evo).isNotEmpty()
            assertThat(evo.first().nameEn.lowercase()).contains("olive")
            assertThat(evo.first().name(italian = true).lowercase()).contains("oliva")
            assertThat(soyMilk).isNotEmpty()
            assertThat(soyMilk.first().name(italian = true).lowercase()).contains("soia")
            assertThat(oats).isNotEmpty()
            assertThat(oats.first().name(italian = true).lowercase()).contains("avena")
        }

    @Test
    fun `the plain food beats composite dishes, brands and words it only begins`() =
        runTest {
            fun first(
                query: String,
                hint: WeightState? = null,
            ): String =
                runBlocking {
                    core
                        .search(listOf(query), DietaryProfile.OMNIVORE, hint)
                        .getValue(query)
                        .first()
                        .nameEn
                }

            assertThat(first("apple", WeightState.RAW)).startsWith("Apples, raw")
            assertThat(first("egg", WeightState.RAW)).isEqualTo("Egg, whole, raw, fresh")
            assertThat(first("milk")).startsWith("Milk, whole")
            assertThat(first("whole milk")).startsWith("Milk, whole")
            assertThat(first("red wine")).isEqualTo("Alcoholic beverage, wine, table, red")
            assertThat(first("olive oil")).isEqualTo("Oil, olive, salad or cooking")
            assertThat(first("white rice", WeightState.COOKED)).startsWith("Rice, white")
            assertThat(first("pizza")).doesNotContain("PIZZA HUT")
            assertThat(first("water")).contains("ater")
            assertThat(first("pomodori", WeightState.RAW)).startsWith("Tomatoes, red, ripe, raw")
            assertThat(first("parsley raw", WeightState.RAW)).isEqualTo("Parsley, fresh")
            assertThat(first("egg white cooked", WeightState.COOKED)).startsWith("Egg, white, raw")
            assertThat(first("eggs scrambled", WeightState.COOKED)).isEqualTo("Egg, whole, cooked, scrambled")
            assertThat(first("cheese cottage whole milk", WeightState.AS_SERVED)).startsWith("Cheese, cottage")
            assertThat(first("bacon cooked", WeightState.COOKED)).doesNotContain("rendered fat")
        }

    @Test
    fun `a name USDA lists twice is offered once`() =
        runTest {
            val names = core.search(listOf("broccoli"), DietaryProfile.OMNIVORE).getValue("broccoli").map { it.nameEn.lowercase() }

            assertThat(names).containsNoDuplicates()
        }

    @Test
    fun `English plurals and fiber values load cleanly`() =
        runTest {
            val lentils = core.search(listOf("lentils"), DietaryProfile.VEGAN).getValue("lentils")
            val chickpeas = core.search(listOf("ceci lessati"), DietaryProfile.VEGAN).getValue("ceci lessati")

            assertThat(lentils).isNotEmpty()
            assertThat(chickpeas.first().micronutrientsPer100g[Nutrient.FIBER]).isNotNull()
            assertThat(chickpeas.first().micronutrientsPer100g[Nutrient.FIBER]!!).isGreaterThan(0.0)
        }

    @Test
    fun `candidates carry their nutrients, and an unreported one stays unknown`() =
        runTest {
            val lentils = core.find("cur_lentils_cooked")!!.micronutrientsPer100g
            val seitan = core.find("cur_seitan")!!.micronutrientsPer100g

            assertThat(lentils[Nutrient.IRON]!!).isWithin(0.5).of(3.3)
            assertThat(lentils[Nutrient.FOLATE]!!).isGreaterThan(100.0)
            // A branded label lists a handful of nutrients: the rest is unknown, not zero.
            assertThat(seitan[Nutrient.SODIUM]).isEqualTo(447.0)
            assertThat(seitan[Nutrient.ZINC]).isNull()
        }

    @Test
    fun `plain plant drinks are unfortified and the fortified rows keep B12, D and calcium`() =
        runTest {
            val plain = core.find("cur_soy_drink_unsweetened")!!.micronutrientsPer100g
            val fortified = core.find("cur_soy_drink_unsweetened_fortified")!!.micronutrientsPer100g
            val yeast = core.find("cur_nutritional_yeast")!!.micronutrientsPer100g

            assertThat(plain[Nutrient.VITAMIN_B12]).isEqualTo(0.0)
            assertThat(plain[Nutrient.VITAMIN_D]).isEqualTo(0.0)
            assertThat(fortified[Nutrient.VITAMIN_B12]!!).isGreaterThan(0.5)
            assertThat(fortified[Nutrient.CALCIUM]!!).isGreaterThan(100.0)
            assertThat(yeast[Nutrient.VITAMIN_B12]).isEqualTo(0.0)
            assertThat(yeast[Nutrient.RIBOFLAVIN]).isNull()
        }

    @Test
    fun `search latency stays well under 20 ms per query after warm-up`() =
        runTest {
            // Warm up connection once.
            core.search(listOf("pasta"), DietaryProfile.OMNIVORE)

            val queries =
                listOf(
                    "pasta di semola",
                    "olio evo",
                    "ceci lessati",
                    "tofu affumicato",
                    "latte di soia",
                    "banana",
                    "avena",
                    "riso basmati",
                    "pane integrale",
                    "yogurt",
                )
            val startNs = System.nanoTime()
            core.search(queries, DietaryProfile.VEGAN)
            val avgMs = (System.nanoTime() - startNs) / 1_000_000.0 / queries.size

            assertThat(avgMs).isLessThan(20.0)
        }
}
