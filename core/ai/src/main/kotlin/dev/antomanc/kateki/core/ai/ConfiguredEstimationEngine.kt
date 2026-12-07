package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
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
 * so the user is sent to settings instead of seeing made-up numbers; only a saved meal named
 * exactly ([presets]) still logs, since it needs no model.
 */
class ConfiguredEstimationEngine(
    private val setup: suspend () -> AiSetup?,
    private val presets: PresetShortcut? = null,
    private val build: (AiSetup) -> MealEstimationEngine,
) : MealEstimationEngine {
    private val mutex = Mutex()
    private var current: Pair<AiSetup, MealEstimationEngine>? = null

    override suspend fun estimate(
        input: MealInput,
        diet: DietPreferences,
    ): MealEstimate {
        val engine = engineOrNull() ?: return presets?.match(input) ?: throw notConfigured()
        return engine.estimate(input, diet)
    }

    override suspend fun refine(
        meal: Meal,
        instruction: String,
        diet: DietPreferences,
    ): MealEstimate = (engineOrNull() ?: throw notConfigured()).refine(meal, instruction, diet)

    private suspend fun engineOrNull(): MealEstimationEngine? {
        val next =
            setup()?.takeIf { it.config.isComplete && (!it.config.provider.needsKey || !it.apiKey.isNullOrBlank()) }
                ?: return null
        return mutex.withLock {
            current?.takeIf { it.first == next }?.second ?: build(next).also { current = next to it }
        }
    }
}

private fun notConfigured() = EstimationException("No AI provider configured", EstimationErrorReason.NOT_CONFIGURED)
