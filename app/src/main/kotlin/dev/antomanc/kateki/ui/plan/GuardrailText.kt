package dev.antomanc.kateki.ui.plan

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Guardrail
import dev.antomanc.kateki.core.model.GuardrailAction
import dev.antomanc.kateki.core.model.GuardrailKind
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.core.model.GuardrailUnit
import dev.antomanc.kateki.core.model.MacroPlanner
import dev.antomanc.kateki.ui.components.MarginNoteModel
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import kotlin.math.floor

@Composable
internal fun guardrailTitle(guardrail: Guardrail): String =
    stringResource(
        when (guardrail.kind) {
            GuardrailKind.CUT_DURATION -> R.string.guardrail_cut_duration_title
            GuardrailKind.CUMULATIVE_LOSS -> R.string.guardrail_cumulative_loss_title
            GuardrailKind.METABOLIC_ADAPTATION -> R.string.guardrail_adaptation_title
            GuardrailKind.LOW_ENERGY_BMR -> R.string.guardrail_low_energy_title
            GuardrailKind.LOW_FAT -> R.string.guardrail_low_fat_title
            GuardrailKind.BIOFEEDBACK_FATIGUE -> R.string.guardrail_fatigue_title
            GuardrailKind.CYCLE_SIGNAL -> R.string.guardrail_cycle_title
            GuardrailKind.BULK_RATE_HIGH -> R.string.guardrail_bulk_rate_title
            GuardrailKind.BULK_CEILING_REACHED -> R.string.guardrail_bulk_ceiling_title
            GuardrailKind.SCHEDULED_DIET_BREAK -> R.string.guardrail_scheduled_break_title
            GuardrailKind.GOAL_BMI_LOW -> R.string.guardrail_bmi_title
        },
    )

/** The guardrail in one or two sentences, with the person's own numbers. */
@Composable
internal fun guardrailBody(guardrail: Guardrail): String {
    val formats = rememberFormats()
    val metrics = guardrail.metrics
    val observed = metricValue(metrics.observed, metrics.unit, formats)
    val threshold = metricValue(metrics.threshold, metrics.unit, formats)
    val detail = metrics.detail
    return when (guardrail.kind) {
        GuardrailKind.CUT_DURATION -> {
            stringResource(R.string.guardrail_cut_duration_body, observed, threshold)
        }

        GuardrailKind.CUMULATIVE_LOSS -> {
            weightString(R.string.guardrail_cumulative_loss_body, observed, formats.mass(detail ?: 0.0))
        }

        GuardrailKind.METABOLIC_ADAPTATION -> {
            stringResource(R.string.guardrail_adaptation_body, formats.integer((detail ?: 0.0).toInt()), observed, threshold)
        }

        GuardrailKind.LOW_ENERGY_BMR -> {
            if (guardrail.level == GuardrailLevel.LIMIT) {
                stringResource(R.string.guardrail_low_energy_limit_body, threshold)
            } else {
                stringResource(R.string.guardrail_low_energy_body, observed, threshold)
            }
        }

        GuardrailKind.LOW_FAT -> {
            if (metrics.unit == GuardrailUnit.PERCENT) {
                stringResource(R.string.guardrail_low_fat_share_body, observed, threshold)
            } else {
                stringResource(R.string.guardrail_low_fat_body, observed, threshold)
            }
        }

        GuardrailKind.BIOFEEDBACK_FATIGUE -> {
            stringResource(R.string.guardrail_fatigue_body, observed, metricValue(detail ?: 0.0, metrics.unit, formats))
        }

        GuardrailKind.CYCLE_SIGNAL -> {
            stringResource(R.string.guardrail_cycle_body)
        }

        GuardrailKind.BULK_RATE_HIGH -> {
            stringResource(R.string.guardrail_bulk_rate_body, observed, threshold)
        }

        GuardrailKind.BULK_CEILING_REACHED -> {
            stringResource(R.string.guardrail_bulk_ceiling_body, observed, threshold)
        }

        GuardrailKind.SCHEDULED_DIET_BREAK -> {
            stringResource(R.string.guardrail_scheduled_break_body, observed)
        }

        GuardrailKind.GOAL_BMI_LOW -> {
            stringResource(R.string.guardrail_bmi_body, observed, threshold)
        }
    }
}

/** Why the guardrail matters, for its `Perché?` sheet. */
@Composable
internal fun guardrailWhy(kind: GuardrailKind): String =
    when (kind) {
        GuardrailKind.CUT_DURATION -> {
            stringResource(R.string.guardrail_cut_duration_why)
        }

        GuardrailKind.CUMULATIVE_LOSS -> {
            stringResource(R.string.guardrail_cumulative_loss_why)
        }

        GuardrailKind.METABOLIC_ADAPTATION -> {
            stringResource(R.string.guardrail_adaptation_why)
        }

        GuardrailKind.LOW_ENERGY_BMR -> {
            stringResource(R.string.guardrail_low_energy_why)
        }

        GuardrailKind.BIOFEEDBACK_FATIGUE -> {
            stringResource(R.string.guardrail_fatigue_why)
        }

        GuardrailKind.CYCLE_SIGNAL -> {
            stringResource(R.string.guardrail_cycle_why)
        }

        GuardrailKind.BULK_RATE_HIGH -> {
            stringResource(R.string.guardrail_bulk_rate_why)
        }

        GuardrailKind.BULK_CEILING_REACHED -> {
            stringResource(R.string.guardrail_bulk_ceiling_why)
        }

        GuardrailKind.SCHEDULED_DIET_BREAK -> {
            stringResource(R.string.guardrail_scheduled_break_why)
        }

        GuardrailKind.GOAL_BMI_LOW -> {
            stringResource(R.string.guardrail_bmi_why)
        }

        GuardrailKind.LOW_FAT -> {
            val formats = rememberFormats()
            val threshold = formats.decimal2(MacroPlanner.FAT_FLOOR_G_PER_KG * formats.units.weight.kilograms)
            weightString(R.string.guardrail_low_fat_why, threshold)
        }
    }

/** The label of the guardrail's own action; null when it only asks to be acknowledged. */
@Composable
internal fun guardrailActionLabel(action: GuardrailAction?): String? =
    when (action) {
        GuardrailAction.START_DIET_BREAK -> stringResource(R.string.guardrail_action_break)
        GuardrailAction.TRANSITION_MAINTENANCE -> stringResource(R.string.guardrail_action_maintenance)
        GuardrailAction.SLOW_BULK_RATE -> stringResource(R.string.guardrail_action_slow_bulk)
        GuardrailAction.RAISE_FAT -> stringResource(R.string.guardrail_action_raise_fat)
        GuardrailAction.SWITCH_MANUAL -> stringResource(R.string.guardrail_action_manual)
        GuardrailAction.ACKNOWLEDGE, null -> null
    }

/**
 * The guardrail as a `MarginNote`: a quiet line at level 1, title, body and actions at level 2,
 * and at level 3 the clamped figure in `error` and no dismissal (a limit always shows).
 */
@Composable
internal fun guardrailNote(guardrail: Guardrail): MarginNoteModel {
    val formats = rememberFormats()
    val limit = guardrail.level == GuardrailLevel.LIMIT
    return MarginNoteModel(
        level = guardrail.level,
        title = guardrailTitle(guardrail).takeIf { guardrail.level != GuardrailLevel.INFO },
        body = guardrailBody(guardrail),
        limitValue = if (limit) metricValue(guardrail.metrics.threshold, guardrail.metrics.unit, formats) else null,
        primaryActionLabel = guardrailActionLabel(guardrail.primaryAction).takeIf { guardrail.level != GuardrailLevel.INFO },
        whyLabel = stringResource(R.string.guardrail_why),
        dismissLabel = stringResource(R.string.guardrail_dismiss).takeIf { !limit && guardrail.level != GuardrailLevel.INFO },
    )
}

/** A guardrail figure in its unit: "12 sett.", "10,4 %", "1.450 kcal", "0,58 g/kg". */
@Composable
internal fun metricValue(
    value: Double,
    unit: GuardrailUnit,
    formats: Formats,
): String =
    when (unit) {
        GuardrailUnit.WEEKS -> stringResource(R.string.unit_weeks_short, formats.integer(floor(value).toInt()))
        GuardrailUnit.PERCENT -> stringResource(R.string.unit_percent, formats.decimal(value))
        GuardrailUnit.KCAL -> stringResource(R.string.unit_kcal, formats.integer(value.toInt()))
        GuardrailUnit.G_PER_KG -> weightString(R.string.unit_g_per_kg, formats.decimal2(value * formats.units.weight.kilograms))
        GuardrailUnit.PERCENT_PER_WEEK -> stringResource(R.string.unit_percent_week, formats.decimal2(value))
        GuardrailUnit.KG -> weightString(R.string.unit_kg, formats.mass(value))
        GuardrailUnit.BMI -> formats.decimal(value)
        GuardrailUnit.SIGNALS -> formats.integer(value.toInt())
    }
