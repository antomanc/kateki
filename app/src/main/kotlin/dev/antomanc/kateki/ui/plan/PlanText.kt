package dev.antomanc.kateki.ui.plan

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.MacroStyle
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.weightString
import java.time.LocalDate
import kotlin.math.abs

@Composable
internal fun directionLabel(direction: GoalDirection): String =
    stringResource(
        when (direction) {
            GoalDirection.LOSE -> R.string.goal_lose
            GoalDirection.MAINTAIN -> R.string.goal_maintain
            GoalDirection.GAIN -> R.string.goal_gain
        },
    )

@Composable
internal fun sexLabel(sex: Sex): String =
    stringResource(
        when (sex) {
            Sex.MALE -> R.string.sex_male
            Sex.FEMALE -> R.string.sex_female
            Sex.UNSPECIFIED -> R.string.sex_unspecified
        },
    )

@Composable
internal fun activityLabel(level: ActivityLevel): Pair<String, String> =
    when (level) {
        ActivityLevel.SEDENTARY -> stringResource(R.string.activity_sedentary) to stringResource(R.string.activity_sedentary_body)
        ActivityLevel.LIGHT -> stringResource(R.string.activity_light) to stringResource(R.string.activity_light_body)
        ActivityLevel.MODERATE -> stringResource(R.string.activity_moderate) to stringResource(R.string.activity_moderate_body)
        ActivityLevel.HIGH -> stringResource(R.string.activity_high) to stringResource(R.string.activity_high_body)
    }

@Composable
internal fun styleLabel(style: MacroStyle): String =
    stringResource(
        when (style) {
            MacroStyle.BALANCED -> R.string.style_balanced
            MacroStyle.LOWER_CARB -> R.string.style_lower_carb
            MacroStyle.LOWER_FAT -> R.string.style_lower_fat
        },
    )

/** "Lose 0.4 kg a week", or the percentage before there is a weight to apply it to. */
@Composable
internal fun goalLine(
    goal: PlanGoal,
    weeklyRateKg: Double?,
    formats: Formats,
): String {
    if (goal.direction == GoalDirection.MAINTAIN) return stringResource(R.string.plan_goal_maintain)
    val lose = goal.direction == GoalDirection.LOSE
    return if (weeklyRateKg != null) {
        weightString(if (lose) R.string.plan_goal_lose else R.string.plan_goal_gain, kg(abs(weeklyRateKg), formats))
    } else {
        stringResource(if (lose) R.string.plan_goal_lose_pct else R.string.plan_goal_gain_pct, formats.decimal2(goal.weeklyRatePct))
    }
}

@Composable
internal fun macrosLine(targets: Targets): String = stringResource(R.string.plan_macros, targets.protein, targets.carbs, targets.fat)

/** "Next check-in: Monday", or what the estimate still needs. */
@Composable
internal fun checkInLine(
    status: CheckInStatus,
    formats: Formats,
    today: LocalDate,
): String =
    when (status) {
        CheckInStatus.Off -> {
            stringResource(R.string.checkin_off)
        }

        is CheckInStatus.Due -> {
            stringResource(R.string.checkin_title)
        }

        is CheckInStatus.Upcoming -> {
            val day = if (status.date == today) stringResource(R.string.checkin_today) else formats.weekday(status.date).lowercase()
            val weighIns = pluralStringResource(R.plurals.checkin_weighins, status.weighInsNeeded, status.weighInsNeeded)
            val days = pluralStringResource(R.plurals.checkin_days, status.daysNeeded, status.daysNeeded)
            when {
                status.weighInsNeeded > 0 && status.daysNeeded > 0 -> stringResource(R.string.checkin_waiting_both, day, weighIns, days)
                status.weighInsNeeded > 0 -> stringResource(R.string.checkin_waiting, day, weighIns)
                status.daysNeeded > 0 -> stringResource(R.string.checkin_waiting, day, days)
                else -> stringResource(R.string.checkin_next, day)
            }
        }
    }

/** Kilograms with up to two decimals: "0,4", "0,25". */
internal fun kg(
    value: Double,
    formats: Formats,
): String = formats.rate(value)

/** Kilograms with one decimal: "74,8". */
internal fun kg1(
    value: Double,
    formats: Formats,
): String = formats.mass(value)

/** A date such as "29 gen" with a no-break space, so a wrapped line never leaves the month alone. */
internal fun unbroken(text: String): String = text.replace(' ', '\u00A0')
