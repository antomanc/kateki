package dev.antomanc.kateki.eval

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.CRC32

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

/** A meal and where it came from: its set (the file name) and the folder its photo is relative to. */
data class LoadedMeal(
    val meal: GoldenMeal,
    val set: String,
    val folder: File,
)

/**
 * Which part of the golden meals to run. An optimizer tunes on [DEV] and is judged once on
 * [HOLDOUT], which it never sees: otherwise it fits the prompts to these very meals.
 */
enum class Split { DEV, HOLDOUT, ALL }

object Golden {
    private val json = Json { ignoreUnknownKeys = false }

    /** Share of every set kept for [Split.HOLDOUT], fixed by meal id so it never moves. */
    private const val HOLDOUT_TENTHS = 3
    private const val TENTHS = 10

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

    fun loadAll(files: List<File>): List<LoadedMeal> {
        val meals =
            files.flatMap { file ->
                val folder = file.absoluteFile.parentFile
                load(file).meals.map { LoadedMeal(it, file.nameWithoutExtension, folder) }
            }
        val duplicates = meals.groupBy { it.meal.id }.filterValues { it.size > 1 }.keys
        require(duplicates.isEmpty()) { "Meal ids repeat across sets: ${duplicates.joinToString()}" }
        return meals
    }

    fun splitOf(id: String): Split = if (hash(id) % TENTHS < HOLDOUT_TENTHS) Split.HOLDOUT else Split.DEV

    /**
     * The meals of [split], then at most [sample] of them, the same ones on every run (picked by a
     * hash unrelated to the split's).
     */
    fun select(
        meals: List<LoadedMeal>,
        split: Split,
        sample: Int? = null,
        only: Set<String> = emptySet(),
    ): List<LoadedMeal> {
        val chosen =
            meals.filter { (only.isEmpty() || it.meal.id in only) && (split == Split.ALL || splitOf(it.meal.id) == split) }
        return if (sample == null) chosen else chosen.sortedBy { hash("sample:${it.meal.id}") }.take(sample)
    }

    private fun hash(text: String): Long = CRC32().apply { update(text.toByteArray()) }.value
}
