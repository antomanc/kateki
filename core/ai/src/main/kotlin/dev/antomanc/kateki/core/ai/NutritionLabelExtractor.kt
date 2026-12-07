package dev.antomanc.kateki.core.ai

import dev.antomanc.kateki.core.model.NutritionLabel

/**
 * Reads the nutrition facts table on a photo of a pack, for a barcode Open Food Facts does not
 * know. Failures throw [EstimationException] with the reason the user is told.
 */
fun interface NutritionLabelExtractor {
    suspend fun extract(photoUri: String): NutritionLabel
}

/** Follows the user's current provider like [ConfiguredEstimationEngine]; without one, `NOT_CONFIGURED`. */
class ConfiguredLabelExtractor(
    setup: suspend () -> AiSetup?,
    build: (AiSetup) -> NutritionLabelExtractor,
) : NutritionLabelExtractor {
    private val extractors = PerSetup(setup, build)

    override suspend fun extract(photoUri: String): NutritionLabel = (extractors.current() ?: throw notConfigured()).extract(photoUri)
}
