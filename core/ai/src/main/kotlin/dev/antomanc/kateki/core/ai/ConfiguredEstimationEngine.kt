package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.reweigh
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A provider choice with the key the store holds for it (null for keyless local servers). */
data class AiSetup(
    val config: AiConfig,
    val apiKey: String?,
) {
    override fun toString(): String = "AiSetup(config=$config, apiKey=${if (apiKey == null) "none" else "set"})"
}

/**
 * Follows the user's current provider: each call reads the setup and reuses the engine built
 * for it until the setup changes. Without a usable setup the meal fails as `NOT_CONFIGURED`,
 * so the user is sent to settings instead of seeing made-up numbers. Exact saved meals, explicit
 * weights for saved foods and unambiguous corrections do not need a model.
 */
class ConfiguredEstimationEngine(
    private val setup: suspend () -> AiSetup?,
    private val presets: PresetShortcut? = null,
    build: (AiSetup) -> MealEstimationEngine,
) : MealEstimationEngine {
    private val engines = PerSetup(setup, build)

    override suspend fun estimate(
        input: MealInput,
        diet: DietPreferences,
    ): MealEstimate {
        val engine = engines.current() ?: return presets?.match(input) ?: throw notConfigured()
        return engine.estimate(input, diet)
    }

    override suspend fun refine(
        meal: Meal,
        instruction: String,
        diet: DietPreferences,
    ): MealEstimate {
        meal.reweigh(instruction)?.let { items ->
            val checked = AtwaterValidator.validate(items)
            if (checked.rejected.isNotEmpty()) throw EstimationException("A saved food has impossible values")
            return MealEstimate(meal.title, checked.items, photo = meal.photo)
        }
        return (engines.current() ?: throw notConfigured()).refine(meal, instruction, diet)
    }
}

/** What [setup] currently asks for, built once per setup; null without a usable provider and key. */
internal class PerSetup<T : Any>(
    private val setup: suspend () -> AiSetup?,
    private val build: (AiSetup) -> T,
) {
    private val mutex = Mutex()
    private var current: Pair<AiSetup, T>? = null

    suspend fun current(): T? {
        val next =
            setup()?.takeIf { it.config.isComplete && (!it.config.provider.needsKey || !it.apiKey.isNullOrBlank()) }
                ?: return null
        return mutex.withLock {
            current?.takeIf { it.first == next }?.second ?: build(next).also { current = next to it }
        }
    }
}

internal fun notConfigured() = EstimationException("No AI provider configured", EstimationErrorReason.NOT_CONFIGURED)
