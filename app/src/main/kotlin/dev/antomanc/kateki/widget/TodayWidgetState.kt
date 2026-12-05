package dev.antomanc.kateki.widget

import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.plan.PlanRepository
import dev.antomanc.kateki.core.data.plan.targetsOn
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/** What the home screen widget shows: today's numbers, one ink segment per estimated meal, the theme. */
data class TodayWidgetState(
    val summary: DaySummary,
    /** Each ready meal's share of the kcal target, in diary order, as the hero's ink bar draws it. */
    val segments: List<Float>,
    val theme: ThemePreference,
) {
    companion object {
        fun of(
            meals: List<Meal>,
            settings: UserSettings,
            targets: Targets,
        ): TodayWidgetState {
            val target = targets.kcal
            return TodayWidgetState(
                summary = NutritionCalculator.summary(meals, targets),
                segments =
                    meals
                        .filter { it.status == MealStatus.READY }
                        .map { if (target > 0) it.totalKcalRounded.toFloat() / target else 0f },
                theme = settings.theme,
            )
        }

        private val SampleTargets = Targets(kcal = 2300, protein = 140, carbs = 260, fat = 75)

        /** The picker's preview: a plausible afternoon, in the system theme. */
        val Sample =
            TodayWidgetState(
                summary = DaySummary(RoundedNutrients(948, 31, 131, 32), SampleTargets, remainingKcal = 1352),
                segments = listOf(314f, 6f, 444f, 184f).map { it / SampleTargets.kcal },
                theme = ThemePreference.SYSTEM,
            )
    }
}

/** Today's widget state, live: follows the diary, the settings and the plan, and moves on at midnight. */
@OptIn(ExperimentalCoroutinesApi::class)
fun todayWidgetStates(
    diary: DiaryRepository,
    settings: SettingsRepository,
    plan: PlanRepository,
    clock: Clock,
): Flow<TodayWidgetState> =
    days(clock)
        .flatMapLatest { day ->
            combine(diary.meals(day), settings.settings, plan.targetsOn(day)) { meals, currentSettings, targets ->
                TodayWidgetState.of(meals, currentSettings, targets.targets)
            }
        }.distinctUntilChanged()

/** Today's date, again at each local midnight. */
internal fun days(clock: Clock): Flow<LocalDate> =
    flow {
        while (true) {
            val now = ZonedDateTime.now(clock)
            emit(now.toLocalDate())
            val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
            delay(Duration.between(now, midnight).toMillis().coerceAtLeast(1))
        }
    }
