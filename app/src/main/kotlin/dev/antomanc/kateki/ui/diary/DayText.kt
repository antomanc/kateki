package dev.antomanc.kateki.ui.diary

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.components.MacroLabels
import dev.antomanc.kateki.ui.format.Formats
import java.time.LocalDate

/** Short failure reason shown directly on an error meal row. */
@Composable
fun shortErrorLabel(reason: EstimationErrorReason?): String {
    val res =
        when (reason) {
            EstimationErrorReason.NOT_CONFIGURED -> R.string.error_short_not_configured
            EstimationErrorReason.AUTH -> R.string.error_short_auth
            EstimationErrorReason.RATE_LIMIT -> R.string.error_short_rate_limit
            EstimationErrorReason.TIMEOUT -> R.string.error_short_timeout
            EstimationErrorReason.PROVIDER -> R.string.error_short_provider
            EstimationErrorReason.UNREADABLE -> R.string.error_short_unreadable
            EstimationErrorReason.OFFLINE, null -> R.string.meal_failed
        }
    return stringResource(res)
}

@Composable
fun dayTitle(
    date: LocalDate,
    today: LocalDate,
    formats: Formats,
): String =
    when (date) {
        today -> stringResource(R.string.day_today)
        today.minusDays(1) -> stringResource(R.string.day_yesterday)
        today.plusDays(1) -> stringResource(R.string.day_tomorrow)
        else -> formats.weekday(date)
    }

@Composable
fun macroLabels(): MacroLabels {
    val p = stringResource(R.string.macro_protein_letter)
    val c = stringResource(R.string.macro_carbs_letter)
    val f = stringResource(R.string.macro_fat_letter)
    val names =
        mapOf(
            p to stringResource(R.string.macro_protein_name),
            c to stringResource(R.string.macro_carbs_name),
            f to stringResource(R.string.macro_fat_name),
        )
    val resources = LocalResources.current
    return MacroLabels(p, c, f) { letter, eaten, target ->
        resources.getString(R.string.macro_description, names[letter] ?: letter, eaten, target)
    }
}

@Composable
fun WeightState.badge(): String? =
    when (this) {
        WeightState.RAW -> stringResource(R.string.state_raw)
        WeightState.COOKED -> stringResource(R.string.state_cooked)
        WeightState.AS_SERVED -> null
    }

@Composable
fun NutritionSource.badge(): String =
    stringResource(
        when (this) {
            NutritionSource.PRESET -> R.string.source_preset
            NutritionSource.CREA -> R.string.source_crea
            NutritionSource.USDA -> R.string.source_usda
            NutritionSource.CURATED -> R.string.source_curated
            NutritionSource.OFF -> R.string.source_off
            NutritionSource.AI_ESTIMATE -> R.string.source_estimate
        },
    )
