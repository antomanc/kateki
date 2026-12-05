package dev.antomanc.kateki.ui.day

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.platform.DictationProblem
import dev.antomanc.kateki.ui.components.MacroLabels
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.rememberFormats
import java.time.LocalDate
import java.util.Locale

@Composable
fun DayMessage.text(): String =
    when (this) {
        is DayMessage.GramsRemembered -> {
            stringResource(R.string.toast_grams, grams, itemName.lowercaseFirst())
        }

        is DayMessage.ItemRemoved -> {
            stringResource(R.string.toast_removed, itemName.lowercaseFirst())
        }

        is DayMessage.ClarificationAnswered -> {
            stringResource(R.string.toast_answer, answer.lowercaseFirst())
        }

        is DayMessage.PresetAdded -> {
            stringResource(R.string.toast_preset_added, name.lowercaseFirst())
        }

        is DayMessage.PresetDeleted -> {
            stringResource(R.string.toast_preset_deleted, name.lowercaseFirst())
        }

        is DayMessage.PresetRenamed -> {
            stringResource(R.string.toast_preset_renamed, name)
        }

        is DayMessage.IngredientAdded -> {
            stringResource(R.string.toast_ingredient_added, name.lowercaseFirst())
        }

        is DayMessage.WeightStateConverted -> {
            val stateLabel = state.badge().orEmpty()
            stringResource(R.string.toast_weight_state_converted, itemName, stateLabel)
        }

        is DayMessage.WeightStateUnavailable -> {
            stringResource(R.string.toast_weight_state_unavailable, itemName.lowercaseFirst())
        }

        DayMessage.DayCopied -> {
            stringResource(R.string.toast_day_copied)
        }

        is DayMessage.TimeUpdated -> {
            stringResource(R.string.toast_time_updated, rememberFormats().time(time))
        }

        DayMessage.MealDeleted -> {
            stringResource(R.string.toast_meal_deleted)
        }

        DayMessage.SavedAsPreset -> {
            stringResource(R.string.toast_saved_preset)
        }

        DayMessage.Refined -> {
            stringResource(R.string.toast_refined)
        }

        DayMessage.MicrophoneDenied -> {
            stringResource(R.string.toast_mic_denied)
        }

        DayMessage.ProductNotFound -> {
            stringResource(R.string.toast_product_not_found)
        }

        DayMessage.ProductLookupFailed -> {
            stringResource(R.string.toast_product_lookup_failed)
        }

        DayMessage.PhotoFailed -> {
            stringResource(R.string.toast_photo_failed)
        }

        DayMessage.CameraDenied -> {
            stringResource(R.string.toast_camera_denied)
        }

        DayMessage.Repeated -> {
            stringResource(R.string.toast_repeated)
        }

        is DayMessage.Split -> {
            stringResource(R.string.toast_split, kcal)
        }

        DayMessage.Queued -> {
            stringResource(R.string.toast_queued)
        }

        is DayMessage.DictationFailed -> {
            dictationText(problem)
        }

        is DayMessage.EstimateFailed -> {
            estimationErrorText(reason)
        }

        is DayMessage.WeightLogged -> {
            stringResource(R.string.toast_weight_logged, String.format(Locale.getDefault(), "%.1f", weightKg))
        }

        is DayMessage.AdaptiveTargetsApplied -> {
            stringResource(R.string.toast_adaptive_applied, rememberFormats().integer(kcal))
        }
    }

@Composable
private fun dictationText(problem: DictationProblem): String =
    stringResource(
        when (problem) {
            DictationProblem.UNAVAILABLE -> R.string.dictation_unavailable
            DictationProblem.OFFLINE -> R.string.dictation_offline
            DictationProblem.LANGUAGE -> R.string.dictation_language
            DictationProblem.NO_PERMISSION -> R.string.toast_mic_denied
        },
    )

@Composable
private fun estimationErrorText(reason: EstimationException.Reason): String =
    stringResource(
        when (reason) {
            EstimationException.Reason.NOT_CONFIGURED -> R.string.error_not_configured
            EstimationException.Reason.AUTH -> R.string.error_auth
            EstimationException.Reason.RATE_LIMIT -> R.string.error_rate_limit
            EstimationException.Reason.OFFLINE -> R.string.error_offline
            EstimationException.Reason.PROVIDER -> R.string.error_provider
            EstimationException.Reason.UNREADABLE -> R.string.error_unreadable
        },
    )

/** Short failure reason shown directly on an error meal row. */
@Composable
fun shortErrorLabel(errorMessage: String?): String {
    val reason = errorMessage?.let { runCatching { EstimationException.Reason.valueOf(it) }.getOrNull() }
    val res =
        when (reason) {
            EstimationException.Reason.NOT_CONFIGURED -> R.string.error_short_not_configured
            EstimationException.Reason.AUTH -> R.string.error_short_auth
            EstimationException.Reason.RATE_LIMIT -> R.string.error_short_rate_limit
            EstimationException.Reason.PROVIDER -> R.string.error_short_provider
            EstimationException.Reason.UNREADABLE -> R.string.error_short_unreadable
            EstimationException.Reason.OFFLINE, null -> R.string.meal_failed
        }
    return stringResource(res)
}

/** Lowercases only the first letter, so "Olio EVO" reads "olio EVO" mid-sentence. */
internal fun String.lowercaseFirst() = replaceFirstChar { it.lowercaseChar() }

@Composable
fun dayTitle(
    date: LocalDate,
    today: LocalDate,
    formats: Formats,
): String =
    when (date) {
        today -> stringResource(R.string.day_today)
        today.minusDays(1) -> stringResource(R.string.day_yesterday)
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
