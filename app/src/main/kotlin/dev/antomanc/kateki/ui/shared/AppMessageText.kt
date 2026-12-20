package dev.antomanc.kateki.ui.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.platform.DictationProblem
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import java.time.LocalDate

@Composable
fun AppMessage.text(): String =
    when (this) {
        is AppMessage.ItemRemoved -> {
            stringResource(R.string.toast_removed, itemName.lowercaseFirst())
        }

        is AppMessage.ClarificationAnswered -> {
            stringResource(R.string.toast_answer, answer.lowercaseFirst())
        }

        is AppMessage.PresetAdded -> {
            stringResource(R.string.toast_preset_added, name.lowercaseFirst())
        }

        is AppMessage.PresetDeleted -> {
            stringResource(R.string.toast_preset_deleted, name.lowercaseFirst())
        }

        is AppMessage.PresetRenamed -> {
            stringResource(R.string.toast_preset_renamed, name)
        }

        is AppMessage.MemoryDeleted -> {
            stringResource(R.string.toast_memory_deleted, name.lowercaseFirst())
        }

        is AppMessage.CopiedToDay -> {
            stringResource(R.string.toast_copied_day, relativeDayLabel(date, today))
        }

        is AppMessage.CopiedToDays -> {
            stringResource(R.string.toast_copied_days, count)
        }

        is AppMessage.MovedToDay -> {
            stringResource(R.string.toast_moved_day, relativeDayLabel(date, today))
        }

        is AppMessage.MovedToTime -> {
            stringResource(R.string.toast_moved_time, rememberFormats().time(time))
        }

        AppMessage.AgentConflict -> {
            stringResource(R.string.agent_conflict)
        }

        AppMessage.AgentUpdated -> {
            stringResource(R.string.agent_updated)
        }

        AppMessage.DayCopied -> {
            stringResource(R.string.toast_day_copied)
        }

        is AppMessage.TimeUpdated -> {
            stringResource(R.string.toast_time_updated, rememberFormats().time(time))
        }

        AppMessage.MealDeleted -> {
            stringResource(R.string.toast_meal_deleted)
        }

        AppMessage.SavedAsPreset -> {
            stringResource(R.string.toast_saved_preset)
        }

        AppMessage.Refined -> {
            stringResource(R.string.toast_refined)
        }

        AppMessage.MicrophoneDenied -> {
            stringResource(R.string.toast_mic_denied)
        }

        AppMessage.ProductNotFound -> {
            stringResource(R.string.toast_product_not_found)
        }

        AppMessage.ProductLookupFailed -> {
            stringResource(R.string.toast_product_lookup_failed)
        }

        AppMessage.PhotoFailed -> {
            stringResource(R.string.toast_photo_failed)
        }

        AppMessage.CameraDenied -> {
            stringResource(R.string.toast_camera_denied)
        }

        is AppMessage.Split -> {
            stringResource(R.string.toast_split, kcal)
        }

        AppMessage.Queued -> {
            stringResource(R.string.toast_queued)
        }

        is AppMessage.DictationFailed -> {
            dictationText(problem)
        }

        is AppMessage.EstimateFailed -> {
            estimationErrorText(reason)
        }

        is AppMessage.WeightLogged -> {
            weightString(R.string.toast_weight_logged, rememberFormats().kilograms(weightKg))
        }

        is AppMessage.AdaptiveTargetsApplied -> {
            stringResource(R.string.toast_adaptive_applied, rememberFormats().integer(kcal))
        }

        is AppMessage.PhaseStarted -> {
            stringResource(R.string.toast_phase_started, stringResource(strategy.nameRes()))
        }

        AppMessage.DietBreakStarted -> {
            stringResource(R.string.toast_diet_break_started)
        }

        AppMessage.DietBreakExtended -> {
            stringResource(R.string.toast_diet_break_extended)
        }

        AppMessage.DietBreakEnded -> {
            stringResource(R.string.toast_diet_break_ended)
        }

        AppMessage.InformalBreakRecorded -> {
            stringResource(R.string.toast_informal_break_recorded)
        }

        AppMessage.CheckInKept -> {
            stringResource(R.string.toast_check_in_kept)
        }

        AppMessage.PhaseCompleted -> {
            stringResource(R.string.toast_phase_completed)
        }

        is AppMessage.AddedToSitting -> {
            stringResource(R.string.toast_added_to_sitting, rememberFormats().time(time))
        }

        AppMessage.MealSeparated -> {
            stringResource(R.string.toast_meal_separated)
        }

        is AppMessage.MealJoined -> {
            stringResource(R.string.toast_meal_joined, rememberFormats().time(time))
        }

        AppMessage.SittingDeleted -> {
            stringResource(R.string.toast_sitting_deleted)
        }
    }

@Composable
private fun relativeDayLabel(
    date: LocalDate,
    today: LocalDate,
): String =
    when (date) {
        today -> stringResource(R.string.day_today)
        today.minusDays(1) -> stringResource(R.string.day_yesterday)
        today.plusDays(1) -> stringResource(R.string.day_tomorrow)
        else -> rememberFormats().dayMonth(date)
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
private fun estimationErrorText(reason: EstimationErrorReason): String =
    stringResource(
        when (reason) {
            EstimationErrorReason.NOT_CONFIGURED -> R.string.error_not_configured
            EstimationErrorReason.AUTH -> R.string.error_auth
            EstimationErrorReason.RATE_LIMIT -> R.string.error_rate_limit
            EstimationErrorReason.OFFLINE -> R.string.error_offline
            EstimationErrorReason.TIMEOUT -> R.string.error_timeout
            EstimationErrorReason.PROVIDER -> R.string.error_provider
            EstimationErrorReason.UNREADABLE -> R.string.error_unreadable
        },
    )

/** Lowercases only the first letter, so "Olio EVO" reads "olio EVO" mid-sentence. */
internal fun String.lowercaseFirst() = replaceFirstChar { it.lowercaseChar() }
