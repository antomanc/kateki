package dev.antomanc.kateki.core.sync

import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Supplement
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.WeightEntry
import java.time.DayOfWeek
import java.time.LocalDate

fun SyncWeightLog.toDomain(): WeightEntry = WeightEntry(LocalDate.parse(date), weightKg, timestampMs)

fun WeightEntry.toSyncWeight(): SyncWeightLog = SyncWeightLog(date.toString(), weightKg, timestampMs)

fun SyncPlanBudget.toDomain(): PlanBudget =
    PlanBudget(
        effectiveFrom = LocalDate.parse(effectiveFrom),
        average = Targets(kcal, protein, carbs, fat),
        training =
            TrainingSplit(
                enabled = trainingEnabled,
                days = trainingDays.mapNotNull { runCatching { DayOfWeek.of(it) }.getOrNull() }.toSet(),
                bonusPct = trainingBonusPct,
            ),
        origin = origin,
    )

fun PlanBudget.toSyncBudget(): SyncPlanBudget =
    SyncPlanBudget(
        effectiveFrom = effectiveFrom.toString(),
        kcal = average.kcal,
        protein = average.protein,
        carbs = average.carbs,
        fat = average.fat,
        trainingEnabled = training.enabled,
        trainingDays = training.days.map { it.value }.sorted(),
        trainingBonusPct = training.bonusPct,
        origin = origin,
    )

fun SyncSupplement.toDomain(): Supplement =
    Supplement(
        id = id.toLongOrNull() ?: id.hashCode().toLong(),
        name = name,
        doses = doses.entries.mapNotNull { (k, v) -> Nutrient.fromKey(k)?.let { it to v } }.toMap(),
        days = days.mapNotNull { runCatching { DayOfWeek.of(it) }.getOrNull() }.toSet(),
        since = LocalDate.parse(since),
        until = until?.let(LocalDate::parse),
    )

fun Supplement.toSyncSupplement(): SyncSupplement =
    SyncSupplement(
        id = id.toString(),
        name = name,
        doses = doses.entries.associate { (k, v) -> k.key to v },
        days = days.map { it.value }.sorted(),
        since = since.toString(),
        until = until?.toString(),
    )

fun SyncPlanSettings.toDomain(): PlanSettings =
    PlanSettings(
        mode = mode,
        profile = BodyProfile(sex, birthYear, heightCm, activity, experience, bodyFatPct),
        goal = PlanGoal(goalDirection, weeklyRatePct, targetWeightKg),
        proteinPerKg = proteinPerKg,
        macroStyle = macroStyle,
        customFat = customFat,
        checkInDay = runCatching { DayOfWeek.of(checkInDay) }.getOrDefault(DayOfWeek.MONDAY),
        lastCheckIn = lastCheckIn?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        autoMacros = autoMacros,
        dismissedGuardrails = dismissedGuardrails,
        intakeReviews = intakeReviews,
    )

fun PlanSettings.toSyncPlanSettings(): SyncPlanSettings =
    SyncPlanSettings(
        mode = mode,
        sex = profile.sex,
        birthYear = profile.birthYear,
        heightCm = profile.heightCm,
        activity = profile.activity,
        experience = profile.experience,
        bodyFatPct = profile.bodyFatPct,
        goalDirection = goal.direction,
        weeklyRatePct = goal.weeklyRatePct,
        targetWeightKg = goal.targetWeightKg,
        proteinPerKg = proteinPerKg,
        macroStyle = macroStyle,
        customFat = customFat,
        checkInDay = checkInDay.value,
        lastCheckIn = lastCheckIn?.toString(),
        autoMacros = autoMacros,
        dismissedGuardrails = dismissedGuardrails,
        intakeReviews = intakeReviews,
    )

fun SyncSettings.dietPreferences(): DietPreferences = DietPreferences(dietProfile, dietNotes)
