package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * One weighed meal of the golden set (SPEC §6): what the user would have typed or photographed,
 * and what was on the scale. [photo] is relative to the golden file's folder.
 */
@Serializable
data class GoldenMeal(
    val id: String,
    val text: String = "",
    val photo: String? = null,
    val profile: DietaryProfile = DietaryProfile.OMNIVORE,
    val notes: String = "",
    val language: Language = Language.IT,
    val truth: Truth,
) {
    init {
        require(text.isNotBlank() || photo != null) { "Meal $id has neither text nor photo" }
    }
}

/** Weighed totals, and the items worth checking one by one. */
@Serializable
data class Truth(
    val kcal: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
    val items: List<TruthItem> = emptyList(),
)

/**
 * An item the estimate must contain: the first estimated item whose name contains [keyword]
 * (in the meal's language, case-insensitive) is compared with it.
 */
@Serializable
data class TruthItem(
    val keyword: String,
    val grams: Double? = null,
    val state: WeightState? = null,
)

/** [about] is free text for whoever reads the file: where the meals come from, how they were weighed. */
@Serializable
data class GoldenSet(
    val meals: List<GoldenMeal>,
    val about: String = "",
)

object Golden {
    private val json = Json { ignoreUnknownKeys = false }

    fun parse(text: String): GoldenSet {
        val set = json.decodeFromString<GoldenSet>(text)
        val duplicates =
            set.meals
                .groupBy { it.id }
                .filterValues { it.size > 1 }
                .keys
        require(duplicates.isEmpty()) { "Duplicate meal ids: ${duplicates.joinToString()}" }
        return set
    }

    fun load(file: File): GoldenSet = parse(file.readText())
}
