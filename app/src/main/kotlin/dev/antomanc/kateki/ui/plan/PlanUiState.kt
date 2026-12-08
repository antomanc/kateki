package dev.antomanc.kateki.ui.plan

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DayTargets
import dev.antomanc.kateki.core.model.MacroStyle
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TdeeConfidence
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.ui.shared.Toast
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentSetOf
import java.time.DayOfWeek
import java.time.LocalDate

/** Things the plan should say out loud, one quiet line each. */
enum class PlanWarning {
    /** The target weight is under a body mass index of 18.5. */
    GOAL_BMI_LOW,

    /** Gaining faster than 0.5 % a week. */
    FAST_GAIN,

    /** The goal asked for less than resting energy; the plan stops at the floor. */
    AT_FLOOR,

    /** Without sex, age, height and activity there is no starting estimate. */
    PROFILE_INCOMPLETE,
}

/** The calorie plan as both tabs show it, and what the plan sheet edits. */
@Immutable
data class PlanUiState(
    val today: LocalDate,
    val settings: PlanSettings = PlanSettings(),
    /** The version in force today. */
    val budget: PlanBudget = PlanBudget.DEFAULT,
    val todayTargets: DayTargets = DayTargets(budget.average, null),
    /** The trend weight, or the last scale reading before there is a trend. */
    val weightKg: Double? = null,
    /** Expenditure solved from the weight trend and the diary. */
    val estimatedTdee: Int? = null,
    val confidence: TdeeConfidence = TdeeConfidence.INSUFFICIENT,
    /** Expenditure estimated from the profile alone. */
    val profileTdee: Int? = null,
    val floorKcal: Int = 0,
    /** What a guided plan would set today from these choices (the onboarding's result). */
    val guidedTargets: Targets? = null,
    val projectedDate: LocalDate? = null,
    /** Signed kg per week for the goal at the current weight. */
    val weeklyRateKg: Double? = null,
    val checkIn: CheckInStatus = CheckInStatus.Off,
    val warnings: ImmutableSet<PlanWarning> = persistentSetOf(),
    val onboardingDone: Boolean = true,
    val toast: Toast? = null,
    val isLoaded: Boolean = false,
) {
    /** Training and rest targets side by side, when the split is on. */
    val splitTargets: Pair<Targets, Targets>?
        get() = if (budget.training.enabled) budget.targetsFor(DayKind.TRAINING) to budget.targetsFor(DayKind.REST) else null

    val isGuided: Boolean get() = settings.mode == PlanMode.COLLABORATIVE
}

/** Every change the plan sheet, the onboarding and the check-in card make. */
interface PlanActions {
    /** The app came on screen: the day may have changed since. */
    fun onShown()

    fun onModeChange(mode: PlanMode)

    fun onProfileChange(profile: BodyProfile)

    /** A weigh-in for today, from the onboarding's ruler. */
    fun onWeightChange(weightKg: Double)

    fun onGoalChange(goal: PlanGoal)

    fun onProteinPerKgChange(perKg: Double)

    fun onMacroStyleChange(style: MacroStyle)

    /** Manual plan: the daily kcal; protein and fat stay, carbs take the difference. */
    fun onManualKcalChange(kcal: Int)

    fun onManualProteinChange(grams: Int)

    /** Manual plan: typed fat grams are kept until the style is picked again. */
    fun onManualFatChange(grams: Int)

    /** One change to the training split, applied to the split as saved, so rapid taps each build on the last. */
    fun onTrainingChange(change: TrainingChange)

    fun onCheckInDayChange(day: DayOfWeek)

    fun onApplyCheckIn()

    fun onKeepCheckIn()

    /** The first-launch setup is done (or skipped): save the plan it describes. */
    fun onFinishOnboarding()

    fun onToastTimeout(toastId: Long)
}

/** One edit to the training split, as the user made it, not the whole split the screen showed. */
sealed interface TrainingChange {
    fun applyTo(split: TrainingSplit): TrainingSplit

    data class Enabled(
        val enabled: Boolean,
    ) : TrainingChange {
        override fun applyTo(split: TrainingSplit) = split.copy(enabled = enabled)
    }

    /** Adds [day] to the training days, or takes it out. */
    data class ToggleDay(
        val day: DayOfWeek,
    ) : TrainingChange {
        override fun applyTo(split: TrainingSplit) = split.copy(days = if (day in split.days) split.days - day else split.days + day)
    }

    data class Bonus(
        val pct: Int,
    ) : TrainingChange {
        override fun applyTo(split: TrainingSplit) = split.copy(bonusPct = pct)
    }
}
