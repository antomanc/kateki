package dev.antomanc.kateki.ui.shared

import androidx.compose.runtime.Immutable
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.platform.DictationProblem
import java.time.LocalDate
import java.time.LocalTime

/** Confirmations and failures from any tab, resolved to localized text by the UI. */
@Immutable
sealed interface AppMessage {
    data class ItemRemoved(
        val itemName: String,
    ) : AppMessage

    data class ClarificationAnswered(
        val answer: String,
    ) : AppMessage

    data class PresetAdded(
        val name: String,
    ) : AppMessage

    data class PresetDeleted(
        val name: String,
    ) : AppMessage

    data class PresetRenamed(
        val name: String,
    ) : AppMessage

    /** A saved product was forgotten in settings. */
    data class MemoryDeleted(
        val name: String,
    ) : AppMessage

    data class CopiedToDay(
        val date: LocalDate,
        val today: LocalDate,
    ) : AppMessage

    data class CopiedToDays(
        val count: Int,
    ) : AppMessage

    data class MovedToDay(
        val date: LocalDate,
        val today: LocalDate,
    ) : AppMessage

    data class MovedToTime(
        val time: LocalTime,
    ) : AppMessage

    data object AgentConflict : AppMessage

    data object AgentUpdated : AppMessage

    data object DayCopied : AppMessage

    data class TimeUpdated(
        val time: LocalTime,
    ) : AppMessage

    data object MealDeleted : AppMessage

    data object SavedAsPreset : AppMessage

    /** The meal is now one portion of the batch, saved among the usuals. */
    data class Split(
        val kcal: Int,
    ) : AppMessage

    data object Refined : AppMessage

    data class DictationFailed(
        val problem: DictationProblem,
    ) : AppMessage

    data object MicrophoneDenied : AppMessage

    /** The barcode is not on Open Food Facts, or its entry lacks nutrition facts. */
    data object ProductNotFound : AppMessage

    data object ProductLookupFailed : AppMessage

    data object PhotoFailed : AppMessage

    data object CameraDenied : AppMessage

    /** No network (or the user's own server is down): the meal waits and is estimated later. */
    data object Queued : AppMessage

    /** A meal or a correction could not be estimated, and why. */
    data class EstimateFailed(
        val reason: EstimationErrorReason,
    ) : AppMessage

    data class WeightLogged(
        val weightKg: Double,
    ) : AppMessage

    data class AdaptiveTargetsApplied(
        val kcal: Int,
    ) : AppMessage

    data class PhaseStarted(
        val strategy: PhaseStrategy,
    ) : AppMessage

    data object DietBreakStarted : AppMessage

    data object DietBreakExtended : AppMessage

    data object DietBreakEnded : AppMessage

    data object InformalBreakRecorded : AppMessage

    /** The weekly check-in kept the plan as it was. */
    data object CheckInKept : AppMessage

    /** A phase archived without a new one: eating at expenditure until the next is chosen. */
    data object PhaseCompleted : AppMessage

    /** A new submission joined an existing sitting on today (or an explicitly attached one). */
    data class AddedToSitting(
        val time: LocalTime,
    ) : AppMessage

    /** One entry was detached from a sitting into a standalone meal. */
    data object MealSeparated : AppMessage

    /** A standalone meal was joined onto the preceding sitting. */
    data class MealJoined(
        val time: LocalTime,
    ) : AppMessage

    data object SittingDeleted : AppMessage
}

/** What the toast's one button does. */
enum class ToastAction { UNDO, OPEN_SETTINGS, SEPARATE }

@Immutable
data class Toast(
    val id: Long,
    val message: AppMessage,
    val action: ToastAction? = null,
)
