package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.agent.AgentMealEstimationEngine
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.ai.llm.LlmTurn
import dev.antomanc.kateki.core.ai.llm.StopReason
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodCandidate
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.serialization.json.JsonArray
import kotlin.math.abs

/**
 * Replay a provider that identifies two labels correctly but reads the memorised serving instead
 * of the typed weight. The outage fixture answers with an error. Neither measures model quality.
 */
internal object ScaleReplay : PersonalFoods, FoodSearch {
    private const val CASES = 100
    private val first = MealItem(1, "off_1", "Tofu", 100.0, Nutrients(135.0, 15.0, 3.0, 7.0), WeightState.AS_SERVED, NutritionSource.OFF)
    private val second = MealItem(2, "off_2", "Oats", 40.0, Nutrients(380.0, 14.0, 65.0, 7.0), WeightState.AS_SERVED, NutritionSource.OFF)
    private val products = listOf(first, second).map { FoodMemory.fromProduct(it, 0) }

    override suspend fun memories(limit: Int) = products.take(limit)

    override suspend fun presets() = emptyList<Preset>()

    override suspend fun search(
        queries: List<String>,
        diet: DietaryProfile,
        weightStateHint: WeightState?,
        limit: Int,
    ) = queries.associateWith { emptyList<FoodCandidate>() }

    override suspend fun find(id: String): FoodCandidate? = null

    suspend fun report(outage: Boolean) {
        val replay = RecordedTurn(outage)
        val agent = AgentMealEstimationEngine(replay, this, this, SequentialIds(), Language.IT, photos = { null })
        var failed = 0
        var grounded = 0
        var kcal = 0
        var grams = 0.0
        repeat(CASES) { run ->
            val weight = 50.5 + run
            val input = MealInput("${weight}g Tofu + 40g Oats")
            val actual =
                try {
                    agent.estimate(input, DietPreferences(DietaryProfile.VEGAN)).items
                } catch (_: EstimationException) {
                    failed++
                    return@repeat
                }
            val reference = listOf(first.copy(grams = weight), second)
            if (actual.map { it.foodKey } == reference.map { it.foodKey }) grounded++
            check(actual.size == reference.size)
            grams += actual.zip(reference).sumOf { (a, b) -> abs(a.grams - b.grams) }
            kcal += abs(NutritionCalculator.mealTotals(actual).kcal - NutritionCalculator.mealTotals(reference).kcal)
        }
        val n = CASES - failed
        val error = if (n == 0) "errors=n/a" else "kcalMAE=${kcal.toDouble() / n} summedGramMAE=${grams / n}"
        println("Replay n=$CASES outage=$outage calls=${replay.calls} failed=$failed grounded=$grounded $error")
    }

    private class RecordedTurn(val outage: Boolean) : LlmClient {
        var calls = 0

        override suspend fun models() = emptyList<String>()

        override suspend fun complete(request: LlmRequest): LlmTurn {
            calls++
            if (outage) throw EstimationException("Synthetic outage")
            val text =
                """{"meal_title":"Bowl","items":[
                {"ref":"mem:off_1","name":"Tofu","grams":100,"weight_state":"AS_SERVED"},
                {"ref":"mem:off_2","name":"Oats","grams":40,"weight_state":"AS_SERVED"}]}"""
            return LlmTurn(text, emptyList(), StopReason.DONE, JsonArray(emptyList()))
        }
    }
}
