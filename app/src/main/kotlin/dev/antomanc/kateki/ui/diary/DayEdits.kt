package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.data.plan.targetsOn
import dev.antomanc.kateki.core.model.ClarificationOption
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.Portions
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.allows
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime

/** The diary writes behind the day screen's one-tap actions; the ViewModel adds the toasts. */
internal class DayEdits(
    private val repos: DayRepositories,
    private val ids: IdSource,
) {
    suspend fun schedule(meal: Meal, dates: List<LocalDate>): Map<LocalDate, Long> {
        val copies = dates.associateWith { meal.freshCopy(ids).copy(groupId = null) }
        repos.diary.schedule(copies)
        return copies.mapValues { it.value.id }
    }

    /** Logs [meal] again on [day] at [time] as a fresh, standalone ready copy. */
    suspend fun repeat(
        meal: Meal,
        day: LocalDate,
        time: LocalTime,
    ): Meal {
        val copy = meal.freshCopy(ids).copy(time = time, groupId = null)
        repos.diary.upsert(day, copy)
        return copy
    }

    /** Keeps [share] of [meal] on [day] and saves the same portion as a preset. */
    suspend fun split(
        meal: Meal,
        day: LocalDate,
        share: Double,
    ): Pair<Meal, Preset> {
        val portion = Portions.scale(meal.items, share)
        val preset = Preset(ids.next(), meal.title, portion.map { it.copy(id = ids.next()) }, meal.photo)
        repos.diary.updateMeal(day, meal.id) { it.withItems(portion).withoutClarification() }
        repos.presets.add(preset)
        return meal.withItems(portion).withoutClarification() to preset
    }

    /** Finds [presetId], resolves its sitting through [assignSitting], and logs it on [day]; null when gone. */
    suspend fun addPreset(
        presetId: Long,
        day: LocalDate,
        time: LocalTime,
        assignSitting: suspend () -> SittingAssignment? = { null },
    ): Triple<Preset, Meal, SittingAssignment?>? {
        val preset =
            repos.presets.presets
                .first()
                .firstOrNull { it.id == presetId } ?: return null
        val assignment = assignSitting()
        val meal =
            Meal(
                id = ids.next(),
                time = assignment?.entryTime ?: time,
                title = preset.name,
                state = MealState.Ready(preset.items.map { it.copy(id = ids.next()) }),
                photo = preset.photo,
                groupId = assignment?.groupId,
            )
        repos.diary.upsert(day, meal)
        repos.presets.recordUse(preset.id)
        return Triple(preset, meal, assignment)
    }

    /** Copies the previous day's ready meals onto [day] (preserving sittings) and returns the new meal ids. */
    suspend fun copyPreviousDay(day: LocalDate): List<Long> {
        val source =
            repos.diary
                .meals(day.minusDays(1))
                .first()
                .filter { it.status == MealStatus.READY }
        val groupMap = mutableMapOf<String, String>()
        return source.map { meal ->
            val remappedGroup = meal.groupId?.let { old -> groupMap.getOrPut(old) { "g-${ids.next()}" } }
            val copy = meal.freshCopy(ids).copy(groupId = remappedGroup)
            repos.diary.upsert(day, copy)
            copy.id
        }
    }

    /** Flips [day] between training and rest; back to the schedule clears the override. */
    suspend fun toggleDayKind(day: LocalDate) {
        val budget = PlanBudget.on(repos.plan.budgets.first(), day)
        val current =
            repos.plan
                .targetsOn(day)
                .first()
                .kind ?: return
        val next = if (current == DayKind.TRAINING) DayKind.REST else DayKind.TRAINING
        repos.plan.setDayKind(day, next.takeUnless { it == budget.scheduledKind(day) })
    }

    /**
     * A scanned product as one item at its declared serving, checked as every estimate is; null
     * when its label fails the Atwater check.
     */
    fun productItem(
        product: BrandedProduct,
        italian: Boolean,
    ): MealItem? {
        val food = product.food
        val item =
            MealItem(
                id = ids.next(),
                foodKey = food.id,
                name = food.name(italian = italian),
                grams = product.servingGrams ?: DEFAULT_SERVING_GRAMS,
                per100g = food.per100g,
                weightState = food.weightState,
                source = food.source,
                micronutrientsPer100g = food.micronutrientsPer100g,
            )
        return AtwaterValidator.validate(listOf(item)).items.singleOrNull()
    }

    /** Logs a pre-validated scanned product item as a one-item meal. */
    suspend fun logProductItem(
        checked: MealItem,
        product: BrandedProduct,
        day: LocalDate,
        time: LocalTime,
        groupId: String? = null,
    ): Meal {
        // The pack in the cupboard: typed or photographed later, it grounds to this label, offline. Kept
        // before the meal, so a scan cancelled in between leaves at most a remembered product. A product
        // the diet rules out is logged but not kept: typed later, the diet's own version should win.
        val diet =
            repos.settings.settings
                .first()
                .diet.profile
        if (diet.allows(product.food.dietClass)) repos.foodMemory.rememberProduct(checked)
        val meal = Meal(ids.next(), time, checked.name, MealState.Ready(listOf(checked)), groupId = groupId)
        repos.diary.upsert(day, meal)
        return meal
    }

    /** Applies the chosen answer; null when the option is gone. */
    suspend fun answerClarification(
        day: LocalDate,
        mealId: Long,
        optionIndex: Int,
    ): ClarificationOption? {
        var chosen: ClarificationOption? = null
        repos.diary.updateMeal(day, mealId) { meal ->
            val option = meal.clarification?.options?.getOrNull(optionIndex) ?: return@updateMeal meal
            chosen = option
            meal.withItems(option.items).withoutClarification()
        }
        return chosen
    }

    /** Removes one ingredient and returns what undo needs to put it back. */
    suspend fun removeItem(
        day: LocalDate,
        mealId: Long,
        itemId: Long,
    ): Undoable.ItemRemoval? {
        var removed: Undoable.ItemRemoval? = null
        repos.diary.updateMeal(day, mealId) { meal ->
            val index = meal.items.indexOfFirst { it.id == itemId }
            if (index < 0) return@updateMeal meal
            removed = Undoable.ItemRemoval(day, mealId, index, meal.items[index])
            meal.withItems(meal.items.filterNot { it.id == itemId })
        }
        return removed
    }

    suspend fun saveAsPreset(meal: Meal) =
        repos.presets.add(Preset(ids.next(), meal.title, meal.items.map { it.copy(id = ids.next()) }, meal.photo))

    private companion object {
        const val DEFAULT_SERVING_GRAMS = 100.0
    }
}

private fun Meal.freshCopy(ids: IdSource) =
    copy(
        id = ids.next(),
        state = MealState.Ready(items.map { it.copy(id = ids.next()) }, input = input),
    )
