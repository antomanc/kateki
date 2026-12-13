package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeighedFood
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

private const val SEARCH_SETTLE_MS = 140L
private const val MIN_QUERY = 3
private const val MAX_RESULTS = 4

/** Rows are suggestions, never automatic substitutions. A tap consumes only its own live draft. */
internal data class ScaleMatches(
    val text: String = "",
    val profile: DietaryProfile? = null,
    val items: ImmutableList<MealItem> = persistentListOf(),
) {
    fun forDraft(ui: Transient, settings: UserSettings): ImmutableList<MealItem> =
        if (ui.draftPhoto == null && text == ui.draft && profile == settings.diet.profile) items else persistentListOf()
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
        drafts.map { if (it.draftPhoto == null && it.composer == ComposerState.Idle) it.draft else "" },
        settings.map { it.diet.profile },
    ) { text, profile -> text to profile }
        .distinctUntilChanged()
        .transformLatest { (text, profile) ->
            emit(ScaleMatches())
            val portion = WeighedFood.parse(text)?.singleOrNull() ?: return@transformLatest
            if (portion.name.length < MIN_QUERY) return@transformLatest
            delay(SEARCH_SETTLE_MS)
            val hits = search.options(portion, profile, italian)
            emit(ScaleMatches(text, profile, hits))
        }
}

/** A broken asset must not stop typing, or send an extra request to the user's model. */
private suspend fun FoodSearch.options(
    portion: WeighedFood,
    profile: DietaryProfile,
    italian: Boolean,
): ImmutableList<MealItem> =
    try {
        val hits = search(listOf(portion.name), profile)[portion.name].orEmpty()
        val items =
            hits.filter { !it.dietConflict && profile.allows(it.dietClass) }.map {
                MealItem(
                    id = 0,
                    foodKey = it.id,
                    name = it.name(italian),
                    grams = portion.grams,
                    per100g = it.per100g,
                    weightState = it.weightState,
                    source = it.source,
                    isAddedFat = it.category == "Fats and Oils" || it.per100g.isLocalAddedFat(it.nameEn),
                    micronutrientsPer100g = it.micronutrientsPer100g,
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
