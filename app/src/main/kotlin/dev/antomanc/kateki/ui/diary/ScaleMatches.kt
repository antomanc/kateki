package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.UserSettings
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
private const val MAX_RESULTS = 24

internal typealias LocalFoodQuery = dev.antomanc.kateki.core.model.LocalFoodQuery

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
