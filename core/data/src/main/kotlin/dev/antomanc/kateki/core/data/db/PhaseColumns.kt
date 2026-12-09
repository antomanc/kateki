package dev.antomanc.kateki.core.data.db

import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.DietBreak
import dev.antomanc.kateki.core.model.GuardrailKind
import dev.antomanc.kateki.core.model.GuardrailLevel
import dev.antomanc.kateki.core.model.GuardrailSnapshot
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.time.LocalDate

// The phases' diet breaks and the check-ins' guardrails on disk (and in backups), as their own
// DTOs like the other JSON columns. Dates are ISO strings.

@Serializable
internal data class DietBreakJson(
    val startDate: String,
    val plannedDays: Int,
    val endDate: String? = null,
    val preBreakKcal: Int,
    val reason: String? = null,
)

/** Kind and level by name: a guardrail this version does not know is dropped, not a failed read. */
@Serializable
internal data class GuardrailSnapshotJson(
    val kind: String,
    val level: String,
)

internal fun DietBreak.toJson() = DietBreakJson(startDate.toString(), plannedDays, endDate?.toString(), preBreakKcal, reason)

internal fun DietBreakJson.toModel() =
    DietBreak(
        startDate = LocalDate.parse(startDate),
        plannedDays = plannedDays,
        endDate = endDate?.let(LocalDate::parse),
        preBreakKcal = preBreakKcal,
        reason = reason,
    )

internal fun GuardrailSnapshot.toJson() = GuardrailSnapshotJson(kind.name, level.name)

internal fun GuardrailSnapshotJson.toModel(): GuardrailSnapshot? {
    val kind = GuardrailKind.entries.firstOrNull { it.name == kind } ?: return null
    val level = GuardrailLevel.entries.firstOrNull { it.name == level } ?: return null
    return GuardrailSnapshot(kind, level)
}

private val DietBreakList = ListSerializer(DietBreakJson.serializer())
private val GuardrailList = ListSerializer(GuardrailSnapshotJson.serializer())

internal fun Phase.toEntity() =
    PhaseEntity(
        id = id,
        kind = kind,
        strategy = strategy,
        startDate = startDate.toString(),
        endDate = endDate?.toString(),
        startWeightKg = startWeightKg,
        endWeightKg = endWeightKg,
        targetWeightKg = targetWeightKg,
        plannedWeeks = plannedWeeks,
        startRatePct = startRatePct,
        endRatePct = endRatePct,
        bandPct = bandPct,
        startTdeeKcal = startTdeeKcal,
        endTdeeKcal = endTdeeKcal,
        maxProgressRatio = maxProgressRatio,
        scheduledBreakEveryWeeks = scheduledBreakEveryWeeks,
        scheduledBreakWeeks = scheduledBreakWeeks,
        dietBreaksJson = StorageJson.encodeToString(DietBreakList, dietBreaks.map { it.toJson() }),
        avgAdherencePct = avgAdherencePct,
        avgKcal = avgKcal,
        closeReason = closeReason,
    )

internal fun PhaseEntity.toModel() =
    Phase(
        id = id,
        kind = kind,
        strategy = strategy,
        startDate = LocalDate.parse(startDate),
        endDate = endDate?.let(LocalDate::parse),
        startWeightKg = startWeightKg,
        endWeightKg = endWeightKg,
        targetWeightKg = targetWeightKg,
        plannedWeeks = plannedWeeks,
        startRatePct = startRatePct,
        endRatePct = endRatePct,
        bandPct = bandPct,
        startTdeeKcal = startTdeeKcal,
        endTdeeKcal = endTdeeKcal,
        maxProgressRatio = maxProgressRatio,
        scheduledBreakEveryWeeks = scheduledBreakEveryWeeks,
        scheduledBreakWeeks = scheduledBreakWeeks,
        dietBreaks = StorageJson.decodeFromString(DietBreakList, dietBreaksJson).map { it.toModel() },
        avgAdherencePct = avgAdherencePct,
        avgKcal = avgKcal,
        closeReason = closeReason,
    )

internal fun WeeklyCheckInLog.toEntity() =
    CheckInLogEntity(
        id = id,
        dateKey = date.toString(),
        phaseId = phaseId,
        trendWeightKg = trendWeightKg,
        estimatedTdeeKcal = estimatedTdeeKcal,
        previousKcal = previousKcal,
        proposedKcal = proposedKcal,
        appliedKcal = appliedKcal,
        appliedProteinG = appliedProteinG,
        appliedCarbsG = appliedCarbsG,
        appliedFatG = appliedFatG,
        decision = decision,
        energy = biofeedback.energy,
        sleep = biofeedback.sleep,
        hunger = biofeedback.hunger,
        training = biofeedback.training,
        cycle = biofeedback.cycle,
        guardrailsJson = StorageJson.encodeToString(GuardrailList, guardrails.map { it.toJson() }),
    )

internal fun CheckInLogEntity.toModel() =
    WeeklyCheckInLog(
        id = id,
        date = LocalDate.parse(dateKey),
        phaseId = phaseId,
        trendWeightKg = trendWeightKg,
        estimatedTdeeKcal = estimatedTdeeKcal,
        previousKcal = previousKcal,
        proposedKcal = proposedKcal,
        appliedKcal = appliedKcal,
        appliedProteinG = appliedProteinG,
        appliedCarbsG = appliedCarbsG,
        appliedFatG = appliedFatG,
        decision = decision,
        biofeedback = Biofeedback(energy, sleep, hunger, training, cycle),
        guardrails = StorageJson.decodeFromString(GuardrailList, guardrailsJson).mapNotNull { it.toModel() },
    )
