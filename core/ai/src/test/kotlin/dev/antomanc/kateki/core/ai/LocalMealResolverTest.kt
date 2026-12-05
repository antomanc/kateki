package dev.antomanc.kateki.core.ai

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.agent.AgentMealEstimationEngine
import dev.antomanc.kateki.core.ai.llm.ImageInput
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.ai.llm.StopReason
import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import org.junit.Test
import java.time.LocalTime

class LocalMealResolverTest {
    private var nextId = 1L
    private val ids = IdSource { nextId++ }

    private val pastaRaw =
        FoodCandidate(
            id = "cur_pasta_raw",
            nameEn = "Pasta, dry",
            nameIt = "Pasta di semola",
            category = "Cereal Grains and Pasta",
            weightState = WeightState.RAW,
            per100g = Nutrients(353.0, 12.5, 72.0, 1.5),
            yieldFactor = 2.3,
            dietClass = DietClass.PLANT,
            source = NutritionSource.CURATED,
        )
    private val oliveOil =
        FoodCandidate(
            id = "cur_olive_oil",
            nameEn = "Olive oil",
            nameIt = "Olio extravergine d'oliva",
            category = "Fats and Oils",
            weightState = WeightState.AS_SERVED,
            per100g = Nutrients(884.0, 0.0, 0.0, 100.0),
            yieldFactor = null,
            dietClass = DietClass.PLANT,
            source = NutritionSource.CURATED,
        )
    private val banana =
        FoodCandidate(
            id = "usda_banana",
            nameEn = "Banana",
            nameIt = "Banana",
            category = "Fruits",
            weightState = WeightState.AS_SERVED,
            per100g = Nutrients(89.0, 1.1, 22.8, 0.3),
            yieldFactor = null,
            dietClass = DietClass.PLANT,
            source = NutritionSource.USDA,
        )

    private val foods =
        object : FoodSearch {
            private val all = listOf(pastaRaw, oliveOil, banana)

            override suspend fun search(
                queries: List<String>,
                diet: DietaryProfile,
                weightStateHint: WeightState?,
                limit: Int,
            ): Map<String, List<FoodCandidate>> =
                queries.associateWith { q ->
                    val lower = q.lowercase()
                    all.filter {
                        it.nameEn.lowercase().contains(lower) ||
                            (it.nameIt?.lowercase()?.contains(lower) == true) ||
                            (lower.contains("olio") && it.id == "cur_olive_oil")
                    }
                }

            override suspend fun find(id: String): FoodCandidate? = all.firstOrNull { it.id == id }
        }

    private val memories = mutableListOf<FoodMemory>()
    private val presets = mutableListOf<Preset>()
    private val personal =
        object : PersonalFoods {
            override suspend fun memories(limit: Int): List<FoodMemory> = memories.take(limit)

            override suspend fun presets(): List<Preset> = presets
        }

    private val resolver = LocalMealResolver(foods, personal, ids, Language.IT)
    private val diet = DietPreferences(DietaryProfile.VEGAN)

    @Test
    fun `explicit multi-ingredient grams resolve locally with zero LLM calls and added fat tagged`() =
        runTest {
            val estimate = resolver.resolve(MealInput("100g pasta di semola cruda, 10g olio extravergine"), diet)

            assertThat(estimate).isNotNull()
            assertThat(estimate!!.items).hasSize(2)
            assertThat(estimate.items[0].grams).isEqualTo(100.0)
            assertThat(estimate.items[0].foodKey).isEqualTo("cur_pasta_raw")
            assertThat(estimate.items[1].grams).isEqualTo(10.0)
            assertThat(estimate.items[1].isAddedFat).isTrue()
        }

    @Test
    fun `counted fruit resolves deterministically`() =
        runTest {
            val estimate = resolver.resolve(MealInput("1 banana"), diet)

            assertThat(estimate).isNotNull()
            assertThat(estimate!!.items.single().grams).isEqualTo(120.0)
            assertThat(estimate.items.single().foodKey).isEqualTo("usda_banana")
        }

    @Test
    fun `vague or composite descriptions return null so the LLM handles them`() =
        runTest {
            assertThat(resolver.resolve(MealInput("un piatto di pasta al pesto"), diet)).isNull()
            assertThat(resolver.resolve(MealInput("pasta e fagioli circa 300g"), diet)).isNull()
            assertThat(resolver.resolve(MealInput("100g pasta", photoUri = "file:///p.webp"), diet)).isNull()
        }

    @Test
    fun `user food memory takes precedence for learned foods`() =
        runTest {
            memories +=
                FoodMemory(
                    canonicalKey = "yogurt_soia",
                    preferredName = "Yogurt di soia",
                    typicalGrams = 150.0,
                    weightState = WeightState.AS_SERVED,
                    per100g = Nutrients(50.0, 4.0, 2.0, 2.5),
                    foodDbId = "off_123",
                    correctionCount = 3,
                    updatedMs = 1L,
                )

            val estimate = resolver.resolve(MealInput("200g yogurt di soia"), diet)

            assertThat(estimate).isNotNull()
            assertThat(estimate!!.items.single().source).isEqualTo(NutritionSource.PRESET)
            assertThat(estimate.items.single().grams).isEqualTo(200.0)
        }

    @Test
    fun `LocalFirstEstimationEngine skips delegate on System 0 hit and respects toggle`() =
        runTest {
            var delegateCalls = 0
            val delegate =
                object : MealEstimationEngine {
                    override suspend fun estimate(
                        input: MealInput,
                        diet: DietPreferences,
                    ): MealEstimate {
                        delegateCalls++
                        return MealEstimate("Delegate", emptyList())
                    }

                    override suspend fun refine(
                        meal: Meal,
                        instruction: String,
                        diet: DietPreferences,
                    ): MealEstimate = MealEstimate("Refined", emptyList())
                }

            var enabled = true
            val engine = LocalFirstEstimationEngine(resolver, delegate) { enabled }

            val fast = engine.estimate(MealInput("1 banana"), diet)
            assertThat(fast.items.single().foodKey).isEqualTo("usda_banana")
            assertThat(delegateCalls).isEqualTo(0)

            enabled = false
            val ai = engine.estimate(MealInput("1 banana"), diet)
            assertThat(ai.title).isEqualTo("Delegate")
            assertThat(delegateCalls).isEqualTo(1)
        }

    @Test
    fun `AgentMealEstimationEngine routes text-only and refine to fastLlm and photos to primary llm`() =
        runTest {
            val answer =
                """{"title":"Banana","items":[{"name":"Banana","grams":120,"weight_state":"AS_SERVED","is_added_fat":false,"per_100g":{"kcal":89,"protein":1.1,"carbs":22.8,"fat":0.3}}]}"""
            var primaryCalls = 0
            var fastCalls = 0
            val primary =
                object : LlmClient {
                    override suspend fun complete(request: LlmRequest): LlmTurn {
                        primaryCalls++
                        return LlmTurn(answer, emptyList(), StopReason.DONE, JsonArray(emptyList()))
                    }

                    override suspend fun models(): List<String> = emptyList()
                }
            val fast =
                object : LlmClient {
                    override suspend fun complete(request: LlmRequest): LlmTurn {
                        fastCalls++
                        return LlmTurn(answer, emptyList(), StopReason.DONE, JsonArray(emptyList()))
                    }

                    override suspend fun models(): List<String> = emptyList()
                }
            val engine =
                AgentMealEstimationEngine(
                    llm = primary,
                    foods = foods,
                    personal = personal,
                    ids = ids,
                    language = Language.IT,
                    photos = { ImageInput("image/webp", "AAAA") },
                    fastLlm = fast,
                )

            engine.estimate(MealInput("uno spuntino veloce"), diet)
            assertThat(fastCalls).isEqualTo(1)
            assertThat(primaryCalls).isEqualTo(0)

            engine.estimate(MealInput("pranzo", photoUri = "file:///plate.webp"), diet)
            assertThat(primaryCalls).isEqualTo(1)
            assertThat(fastCalls).isEqualTo(1)

            val meal =
                Meal(
                    id = 10,
                    time = LocalTime.of(13, 0),
                    title = "Banana",
                    items =
                        listOf(
                            MealItem(1, "usda_banana", "Banana", 120.0, banana.per100g, WeightState.AS_SERVED, NutritionSource.USDA),
                        ),
                    status = MealStatus.READY,
                )
            engine.refine(meal, "mezza banana", diet)
            assertThat(fastCalls).isEqualTo(2)
            assertThat(primaryCalls).isEqualTo(1)
        }
}
