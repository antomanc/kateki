package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.agent.AgentMealEstimationEngine
import dev.antomanc.kateki.core.ai.agent.PhotoReader
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.TokenUsage
import dev.antomanc.kateki.core.model.BrandedFoodSearch
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.SequentialIds
import java.io.File

/**
 * Runs golden meals through the same engine the app uses, one at a time (providers rate-limit),
 * with no personal memory or presets: the eval measures the cold estimate. With [fast], the
 * text-only calls go to it as in the app, and its tokens are counted apart.
 */
class EvalRunner(
    private val llm: LlmClient,
    private val foods: FoodSearch,
    private val branded: BrandedFoodSearch?,
    private val fast: LlmClient? = null,
    private val photos: PhotoReader = FilePhotoReader(),
    private val nanoTime: () -> Long = System::nanoTime,
    private val traceFolder: File? = System.getenv(TRACE_VARIABLE)?.let(::File)?.also { it.mkdirs() },
) {
    suspend fun run(
        meal: GoldenMeal,
        folder: File,
    ): EvalCase {
        val metered = MeteredLlmClient(traced(llm, meal, ""))
        val meteredFast = fast?.let { MeteredLlmClient(traced(it, meal, ".fast")) }
        val engine =
            AgentMealEstimationEngine(metered, foods, NoPersonalFoods, SequentialIds(), meal.language, photos, branded, meteredFast)
        val input = MealInput(text = meal.text, photoUri = meal.photo?.let { File(folder, it).path })
        val start = nanoTime()
        return try {
            val estimate = engine.estimate(input, DietPreferences(meal.profile, meal.notes))
            EvalCase(meal, estimate.items, elapsedMs(start), metered.usedOrZero(), fastUsage = meteredFast.usedOrZero())
        } catch (e: EstimationException) {
            EvalCase(
                meal,
                items = null,
                latencyMs = elapsedMs(start),
                usage = metered.usedOrZero(),
                error = "${e.reason}: ${e.message}",
                fastUsage = meteredFast.usedOrZero(),
            )
        }
    }

    private fun traced(
        client: LlmClient,
        meal: GoldenMeal,
        suffix: String,
    ): LlmClient = traceFolder?.let { folder -> TracingLlmClient(client, File(folder, "${meal.id}$suffix.txt")) } ?: client

    /** No client, or one never called (a text meal on the fast model), used nothing; null only when a turn came back without a count. */
    private fun MeteredLlmClient?.usedOrZero(): TokenUsage? = if (this == null || turns == 0) TokenUsage(0, 0) else usage

    private fun elapsedMs(start: Long): Long = (nanoTime() - start) / NANOS_PER_MS

    private object NoPersonalFoods : PersonalFoods {
        override suspend fun memories(limit: Int): List<FoodMemory> = emptyList()

        override suspend fun presets(): List<Preset> = emptyList()
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L

        /** A folder for one trace file per meal; unset, nothing is written. */
        const val TRACE_VARIABLE = "KATEKI_EVAL_TRACE"
    }
}
