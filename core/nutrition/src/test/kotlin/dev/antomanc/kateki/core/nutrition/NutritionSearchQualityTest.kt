package dev.antomanc.kateki.core.nutrition

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.model.DietaryProfile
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
            assertThat(chickpeas.first().fiberPer100g).isNotNull()
            assertThat(chickpeas.first().fiberPer100g!!).isGreaterThan(0.0)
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
