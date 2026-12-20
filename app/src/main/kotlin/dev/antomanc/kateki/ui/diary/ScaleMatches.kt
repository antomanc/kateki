package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.model.BodyMass
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodMass
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeighedFood
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.core.model.allows
import dev.antomanc.kateki.core.model.isLocalAddedFat
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import java.io.IOException

internal const val SEARCH_SETTLE_MS = 140L
private const val MIN_QUERY = 2
private const val MAX_RESULTS = 24
private const val DEFAULT_PORTION_GRAMS = 100.0
private const val MAX_GRAMS = 3_000.0
private const val GRAMS_PER_KG = 1_000.0
private const val MAX_QUERY_WORDS = 5

private val compoundSeparators = Regex("[+;\\n]")
private val leadingWeight =
    Regex(
        """^(\d{1,4}(?:[.,]\d{1,2})?)\s*(g|gr\.?|grammi?|grams?|oz|lbs?)\s+(.+)$""",
        RegexOption.IGNORE_CASE,
    )
private val trailingWeight =
    Regex(
        """^(.+?)\s+(\d{1,4}(?:[.,]\d{1,2})?)\s*(g|gr\.?|grammi?|grams?|oz|lbs?)$""",
        RegexOption.IGNORE_CASE,
    )
private val leadingPreposition = Regex("""^(?:(?:di|of|de)\s+|d['’]\s*)""", RegexOption.IGNORE_CASE)
private val cookedHints =
    setOf(
        "cotto",
        "cotta",
        "cotti",
        "cotte",
        "lessato",
        "lessati",
        "bollito",
        "bolliti",
        "cooked",
        "boiled",
        "roasted",
        "grilled",
        "baked",
        "steamed",
    )
private val rawHints =
    setOf(
        "crudo",
        "cruda",
        "crudi",
        "crude",
        "secco",
        "secca",
        "secchi",
        "secche",
        "raw",
        "dry",
        "dried",
        "uncooked",
    )

/** Parsed local-database lookup: supports both "150 grammi di legumi" / "125g tofu" and plain "legumi". */
internal data class LocalFoodQuery(
    val name: String,
    val grams: Double,
    val explicitGrams: Boolean,
    val stateHint: WeightState?,
    val measure: String? = null,
) {
    /** A number in a product name is not a portion. Piece weights apply only to their reference food. */
    fun doseFor(foodKey: String): Double? =
        if (explicitGrams) grams else CountedFood.portion(name)?.takeIf { it.first == foodKey }?.second

    companion object {
        fun parse(text: String): LocalFoodQuery? {
            val trimmed = text.trim().replace('\u00a0', ' ').replace('\u202f', ' ')
            if (trimmed.isEmpty() || compoundSeparators.containsMatchIn(trimmed)) return null
            return parseWeighed(trimmed) ?: HouseholdPortion.parse(trimmed)
                ?: parsePlain(trimmed).takeUnless { HouseholdPortion.description(trimmed) }
        }

        private fun parseWeighed(trimmed: String): LocalFoodQuery? =
            WeighedFood.parse(trimmed)?.singleOrNull()?.let { portion ->
                buildQuery(portion.name, portion.grams, explicitGrams = true)
            } ?: leadingWeight.matchEntire(trimmed)?.let { match ->
                val (rawValue, rawUnit, rawName) = match.destructured
                parseWeightGrams(rawValue, rawUnit)?.let { grams -> buildQuery(rawName, grams, explicitGrams = true) }
            } ?: trailingWeight.matchEntire(trimmed)?.let { match ->
                val (rawName, rawValue, rawUnit) = match.destructured
                parseWeightGrams(rawValue, rawUnit)?.let { grams -> buildQuery(rawName, grams, explicitGrams = true) }
            }

        private fun parsePlain(trimmed: String): LocalFoodQuery? {
            val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.size > MAX_QUERY_WORDS) return null
            return buildQuery(trimmed, DEFAULT_PORTION_GRAMS, explicitGrams = false)
        }

        private fun buildQuery(
            rawName: String,
            grams: Double,
            explicitGrams: Boolean,
        ): LocalFoodQuery? {
            val cleaned = if (explicitGrams) leadingPreposition.replace(rawName.trim(), "") else rawName.trim()
            val name = cleaned.trim()
            if (name.length < MIN_QUERY || !name.any(Char::isLetter)) return null
            return LocalFoodQuery(
                name = name,
                grams = grams,
                explicitGrams = explicitGrams,
                stateHint = detectStateHint(name),
            )
        }

        private fun parseWeightGrams(
            rawValue: String,
            rawUnit: String,
        ): Double? {
            val value = rawValue.replace(',', '.').toDoubleOrNull() ?: return null
            val grams =
                when (rawUnit.lowercase().trimEnd('.')) {
                    "oz" -> value * FoodMass.OZ.grams
                    "lb", "lbs" -> value * BodyMass.LB.kilograms * GRAMS_PER_KG
                    else -> value
                }
            return grams.takeIf { it > 0.0 && it <= MAX_GRAMS }
        }

        private fun detectStateHint(name: String): WeightState? {
            val tokens = name.lowercase().split(Regex("""[^\p{L}]+""")).filter { it.isNotEmpty() }
            return when {
                tokens.any { it in cookedHints } -> WeightState.COOKED
                tokens.any { it in rawHints } -> WeightState.RAW
                else -> null
            }
        }
    }
}

/** Rows are suggestions, never automatic substitutions. A tap consumes only its own live draft. */
internal data class ScaleMatches(
    val text: String = "",
    val profile: DietaryProfile? = null,
    val stateFilter: WeightState? = null,
    val items: ImmutableList<MealItem> = persistentListOf(),
    val searching: Boolean = false,
    val batch: Boolean = false,
) {
    fun forDraft(
        ui: Transient,
        settings: UserSettings,
    ): ImmutableList<MealItem> {
        val activeFilter = (ui.overlay as? DayOverlay.QuickAdd)?.stateFilter
        val matchesDraft = ui.draftPhoto == null && text == ui.draft
        val matchesContext = profile == settings.diet.profile && stateFilter == activeFilter
        return if (matchesDraft && matchesContext) items else persistentListOf()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun scaleMatches(
    search: FoodSearch?,
    drafts: Flow<Transient>,
    settings: Flow<UserSettings>,
    italian: Boolean,
): Flow<ScaleMatches> {
    if (search == null) return flowOf(ScaleMatches())
    return combine(
        drafts.map { ui ->
            val text = if (ui.draftPhoto == null && ui.composer == ComposerState.Idle) ui.draft else ""
            val filter = (ui.overlay as? DayOverlay.QuickAdd)?.stateFilter
            text to filter
        },
        settings.map { it.diet.profile },
    ) { (text, filter), profile -> Triple(text, filter, profile) }
        .distinctUntilChanged()
        .transformLatest { (text, filter, profile) ->
            val parts = HouseholdPortion.parts(text)
            if (parts != null) {
                emit(ScaleMatches(text, profile, filter, searching = true))
                delay(SEARCH_SETTLE_MS)
                val items =
                    parts.mapNotNull { part ->
                        val portion = LocalFoodQuery.parse(part) ?: return@mapNotNull null
                        val counted = CountedFood.portion(portion.name) != null
                        if (!portion.explicitGrams && !counted) return@mapNotNull null
                        val candidates = search.options(portion, profile, filter, italian)
                        if (counted) candidates.singleOrNull() else candidates.singleOrNull { it.name.equals(portion.name, true) }
                    }
                val complete = items.size == parts.size
                emit(ScaleMatches(text, profile, filter, if (complete) items.toImmutableList() else persistentListOf(), batch = complete))
                return@transformLatest
            }
            val query = LocalFoodQuery.parse(text)
            emit(ScaleMatches(text, profile, filter, searching = query != null))
            if (query == null) return@transformLatest
            delay(SEARCH_SETTLE_MS)
            val hits = search.options(query, profile, filter, italian)
            emit(ScaleMatches(text, profile, filter, hits))
        }
}

/** A broken asset must not stop typing, or send an extra request to the user's model. */
internal suspend fun FoodSearch.options(
    query: LocalFoodQuery,
    profile: DietaryProfile,
    stateFilter: WeightState?,
    italian: Boolean,
): ImmutableList<MealItem> =
    try {
        val effectiveHint = stateFilter ?: query.stateHint
        val portion = CountedFood.portion(query.name).takeUnless { query.explicitGrams }
        val hits =
            if (portion !=
                null
            ) {
                listOfNotNull(find(portion.first))
            } else {
                suspend fun lookup(text: String) = search(listOf(text), profile, effectiveHint, MAX_RESULTS)[text].orEmpty()
                lookup(query.name).ifEmpty { spellingSuggestion(query.name)?.let { lookup(it) }.orEmpty() }
            }
        val items =
            hits
                .filter { !it.dietConflict && profile.allows(it.dietClass) }
                .filter { stateFilter == null || it.weightState == stateFilter }
                .map {
                    MealItem(
                        id = 0,
                        foodKey = it.id,
                        name = it.name(italian),
                        grams = portion?.second ?: query.grams,
                        per100g = it.per100g,
                        weightState = it.weightState,
                        source = it.source,
                        isAddedFat = it.category == "Fats and Oils" || it.per100g.isLocalAddedFat(it.nameEn),
                        micronutrientsPer100g = it.micronutrientsPer100g,
                        icon = it.icon,
                    )
                }
        AtwaterValidator
            .validate(items)
            .items
            .distinctBy { it.foodKey }
            .take(MAX_RESULTS)
            .toImmutableList()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IOException) {
        persistentListOf()
    } catch (_: RuntimeException) {
        persistentListOf()
    }
