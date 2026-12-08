package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.NutritionLabelExtractor
import dev.antomanc.kateki.core.ai.llm.Effort
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmMessage
import dev.antomanc.kateki.core.ai.llm.LlmRequest
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.NutritionLabel
import dev.antomanc.kateki.core.model.NutritionSource

/**
 * One multimodal call reads the label's table into a JSON schema, with no tools; Kotlin scales
 * the column it read to 100 g, converts salt to sodium, and checks the macros with
 * [AtwaterValidator] as it does for Open Food Facts, whose cache the result joins.
 */
class AgentLabelExtractor(
    private val llm: LlmClient,
    private val language: Language,
    private val photos: PhotoReader,
) : NutritionLabelExtractor {
    override suspend fun extract(photoUri: String): NutritionLabel {
        val image = photos.read(photoUri) ?: throw EstimationException("Photo could not be read", EstimationErrorReason.UNREADABLE)
        val request =
            LlmRequest(
                system = Prompts.label(language, LabelSchema.nutrientList),
                conversation = listOf(LlmMessage.User(READ_LABEL, image)),
                outputSchema = LabelSchema.schema,
                effort = Effort.DEFAULT,
            )
        val label = LabelParser.parse(complete(llm, request).text)
        val per100g = label?.let { AtwaterValidator.checked(it.per100g, NutritionSource.OFF, it.micronutrientsPer100g) }
        // An unreadable table and impossible values are the same to the user: the label could not be read.
        if (label == null || per100g == null) throw EstimationException("No usable nutrition label")
        return label.copy(per100g = per100g)
    }

    private companion object {
        const val READ_LABEL = "(nutrition label photo)"
    }
}
