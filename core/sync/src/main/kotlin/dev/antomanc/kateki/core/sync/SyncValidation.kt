package dev.antomanc.kateki.core.sync

import dev.antomanc.kateki.core.model.AtwaterCheck
import dev.antomanc.kateki.core.model.NutritionSource
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Outcome of validating a sync command or meal draft before queueing or replaying. */
sealed interface SyncValidationResult<out T> {
    data class Valid<T>(
        val value: T,
    ) : SyncValidationResult<T>

    data class Invalid(
        val reason: String,
    ) : SyncValidationResult<Nothing>
}

/**
 * Pure domain validator shared by the MCP server (before queueing) and Android (before Room apply).
 * Enforces SPEC §3.1 (+7 future pre-logging limit), SPEC §5.2 (Atwater checks, finite positive
 * grams, zero micronutrients on AI estimates), and sane weigh-in bounds.
 */
object SyncValidation {
    const val MAX_FUTURE_DAYS = 7L
    const val MAX_ITEMS_PER_MEAL = 50
    const val MAX_GRAMS_PER_ITEM = 3_000.0
    const val MIN_WEIGHT_KG = 20.0
    const val MAX_WEIGHT_KG = 400.0
    private const val MAX_CLOCK_SKEW_MS = 300_000L

    fun validateDraft(
        draft: SyncMealDraft,
        today: LocalDate,
    ): SyncValidationResult<SyncMealDraft> {
        val date = parseDate(draft.date) ?: return SyncValidationResult.Invalid("Invalid ISO date: ${draft.date}")
        if (date.isAfter(today.plusDays(MAX_FUTURE_DAYS))) {
            return SyncValidationResult.Invalid("Date ${draft.date} exceeds the +$MAX_FUTURE_DAYS day pre-logging limit.")
        }
        val time = parseTime(draft.time) ?: return SyncValidationResult.Invalid("Invalid HH:mm time: ${draft.time}")
        val title = draft.title.trim()
        if (title.isEmpty()) return SyncValidationResult.Invalid("Meal title must not be blank.")
        if (draft.items.isEmpty() || draft.items.size > MAX_ITEMS_PER_MEAL) {
            return SyncValidationResult.Invalid("Meal must have between 1 and $MAX_ITEMS_PER_MEAL items.")
        }
        val normalizedItems = mutableListOf<SyncMealItem>()
        for (item in draft.items) {
            when (val checked = validateItem(item)) {
                is SyncValidationResult.Invalid -> return checked
                is SyncValidationResult.Valid -> normalizedItems += checked.value
            }
        }
        val cleanTime = "%02d:%02d".format(time.hour, time.minute)
        return SyncValidationResult.Valid(
            draft.copy(
                date = date.toString(),
                time = cleanTime,
                title = title,
                items = normalizedItems,
            ),
        )
    }

    fun validateItem(item: SyncMealItem): SyncValidationResult<SyncMealItem> {
        val name = item.name.trim()
        if (name.isEmpty()) return SyncValidationResult.Invalid("Ingredient name must not be blank.")
        if (!item.grams.isFinite() || item.grams <= 0.0 || item.grams > MAX_GRAMS_PER_ITEM) {
            return SyncValidationResult.Invalid("Ingredient '$name' grams must be in (0, $MAX_GRAMS_PER_ITEM].")
        }
        val cleanNutrients =
            if (item.source == NutritionSource.AI_ESTIMATE) {
                emptyMap()
            } else {
                if (item.nutrientsPer100g.values.any { !it.isFinite() || it < 0.0 }) {
                    return SyncValidationResult.Invalid("Ingredient '$name' has invalid micronutrient values.")
                }
                item.nutrientsPer100g
            }
        val sanitized = item.copy(name = name, nutrientsPer100g = cleanNutrients)
        val domainItem = sanitized.toDomain()
        val atwater = AtwaterCheck.validate(listOf(domainItem))
        if (atwater.rejected.isNotEmpty() || atwater.items.isEmpty()) {
            return SyncValidationResult.Invalid("Ingredient '$name' failed Atwater validation.")
        }
        val validated = atwater.items.first()
        return SyncValidationResult.Valid(
            sanitized.copy(
                kcalPer100g = validated.per100g.kcal,
                proteinPer100g = validated.per100g.protein,
                carbsPer100g = validated.per100g.carbs,
                fatPer100g = validated.per100g.fat,
            ),
        )
    }

    fun validateWeight(
        dateRaw: String,
        weightKg: Double,
        measuredAtMs: Long,
        today: LocalDate,
        zoneId: ZoneId,
        nowMs: Long,
    ): SyncValidationResult<LocalDate> {
        val date = parseDate(dateRaw) ?: return SyncValidationResult.Invalid("Invalid ISO date: $dateRaw")
        if (date.isAfter(today)) return SyncValidationResult.Invalid("Weight log date $dateRaw cannot be in the future.")
        if (!weightKg.isFinite() || weightKg !in MIN_WEIGHT_KG..MAX_WEIGHT_KG) {
            return SyncValidationResult.Invalid("Weight $weightKg kg is outside $MIN_WEIGHT_KG..$MAX_WEIGHT_KG kg.")
        }
        if (measuredAtMs <= 0L || measuredAtMs > nowMs + MAX_CLOCK_SKEW_MS) {
            return SyncValidationResult.Invalid("measuredAtMs must be positive and not in the future.")
        }
        val measuredDate = Instant.ofEpochMilli(measuredAtMs).atZone(zoneId).toLocalDate()
        if (measuredDate != date) {
            return SyncValidationResult.Invalid("measuredAtMs resolves to $measuredDate in $zoneId, expected $date.")
        }
        return SyncValidationResult.Valid(date)
    }

    fun validateDayKindDate(
        dateRaw: String,
        today: LocalDate,
    ): SyncValidationResult<LocalDate> {
        val date = parseDate(dateRaw) ?: return SyncValidationResult.Invalid("Invalid ISO date: $dateRaw")
        if (date.isAfter(today.plusDays(MAX_FUTURE_DAYS))) {
            return SyncValidationResult.Invalid("Date $dateRaw exceeds the +$MAX_FUTURE_DAYS day limit.")
        }
        return SyncValidationResult.Valid(date)
    }

    private fun parseDate(raw: String): LocalDate? = runCatching { LocalDate.parse(raw) }.getOrNull()

    private fun parseTime(raw: String): LocalTime? = runCatching { LocalTime.parse(raw) }.getOrNull()
}
