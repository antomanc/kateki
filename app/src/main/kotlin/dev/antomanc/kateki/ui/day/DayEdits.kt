package dev.antomanc.kateki.ui.day

import dev.antomanc.kateki.core.ai.AtwaterValidator
import dev.antomanc.kateki.core.model.ClarificationOption
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Portions
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.TargetOrigin
import dev.antomanc.kateki.core.nutrition.off.BrandedProduct
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalTime

/** The diary writes behind the day screen's one-tap actions; the ViewModel adds the toasts. */
internal class DayEdits(
    private val repos: DayRepositories,
    private val ids: IdSource,
) {
    /** Logs [meal] again on [day] at [time] as a fresh, ready copy. */
    suspend fun repeat(
        meal: Meal,
        day: LocalDate,
        time: LocalTime,
    ): Meal {
        val copy = meal.freshCopy().copy(time = time)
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
        repos.diary.updateMeal(day, meal.id) { it.copy(items = portion, clarification = null) }
        repos.presets.add(preset)
        return meal.copy(items = portion) to preset
    }

    /** Logs the preset on [day]; null when it no longer exists. */
    suspend fun addPreset(
        presetId: Long,
        day: LocalDate,
        time: LocalTime,
    ): Preset? {
        val preset =
            repos.presets.presets
                .first()
                .firstOrNull { it.id == presetId } ?: return null
        val meal =
            Meal(
                id = ids.next(),
                time = time,
                title = preset.name,
                items = preset.items.map { it.copy(id = ids.next()) },
                status = MealStatus.READY,
                photo = preset.photo,
            )
        repos.diary.upsert(day, meal)
        repos.presets.recordUse(preset.id)
        return preset
    }

    /** Copies the previous day's ready meals onto [day] and returns the new meal ids. */
    suspend fun copyPreviousDay(day: LocalDate): List<Long> {
        val source =
            repos.diary
                .meals(day.minusDays(1))
                .first()
                .filter { it.status == MealStatus.READY }
        return source.map { meal ->
            val copy = meal.freshCopy()
            repos.diary.upsert(day, copy)
            copy.id
        }
    }

    /** Flips [day] between training and rest; back to the schedule clears the override. */
    suspend fun toggleDayKind(day: LocalDate) {
        val current = repos.settings.settings.first()
        if (!current.trainingTargets.enabled) return
        val override = repos.dailyTargets.observe(day).first()
        val (_, currentKind) = current.resolveDayTargets(day, override)
        val nextKind = if (currentKind == DayKind.TRAINING) DayKind.REST else DayKind.TRAINING
        val scheduledKind = if (day.dayOfWeek.value in current.trainingTargets.trainingDays) DayKind.TRAINING else DayKind.REST
        if (nextKind == scheduledKind) {
            repos.dailyTargets.clear(day)
        } else {
            val target = if (nextKind == DayKind.TRAINING) current.trainingTargets.training else current.targets
            repos.dailyTargets.set(day, target, TargetOrigin.MANUAL)
        }
    }

    /** Logs a scanned product as a one-item meal; null when its label fails the Atwater check. */
    suspend fun logProduct(
        product: BrandedProduct,
        day: LocalDate,
        time: LocalTime,
        italian: Boolean,
    ): Meal? {
        val food = product.food
        val name = food.name(italian = italian)
        val item =
            MealItem(
                id = ids.next(),
                foodKey = food.id,
                name = name,
                grams = product.servingGrams ?: DEFAULT_SERVING_GRAMS,
                per100g = food.per100g,
                weightState = food.weightState,
                source = food.source,
            )
        val checked = AtwaterValidator.validate(listOf(item)).items.singleOrNull() ?: return null
        val meal = Meal(ids.next(), time, name, listOf(checked), MealStatus.READY)
        repos.diary.upsert(day, meal)
        return meal
    }

    /** Applies the chosen answer and remembers its portions; null when the option is gone. */
    suspend fun answerClarification(
        day: LocalDate,
        mealId: Long,
        optionIndex: Int,
    ): ClarificationOption? {
        var chosen: ClarificationOption? = null
        repos.diary.updateMeal(day, mealId) { meal ->
            val option = meal.clarification?.options?.getOrNull(optionIndex) ?: return@updateMeal meal
            chosen = option
            meal.copy(items = option.items, clarification = null)
        }
        chosen?.items?.forEach { repos.foodMemory.recordPortion(it) }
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
            meal.copy(items = meal.items.filterNot { it.id == itemId })
        }
        return removed
    }

    suspend fun saveAsPreset(meal: Meal) =
        repos.presets.add(Preset(ids.next(), meal.title, meal.items.map { it.copy(id = ids.next()) }, meal.photo))

    private fun Meal.freshCopy() =
        copy(
            id = ids.next(),
            items = items.map { it.copy(id = ids.next()) },
            status = MealStatus.READY,
            clarification = null,
            errorMessage = null,
        )

    private companion object {
        const val DEFAULT_SERVING_GRAMS = 100.0
    }
}
