package dev.antomanc.kateki.core.sync

import dev.antomanc.kateki.core.model.Biofeedback
import dev.antomanc.kateki.core.model.DietBreak
import dev.antomanc.kateki.core.model.GuardrailSnapshot
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import java.time.LocalDate

fun SyncPhase.toDomain(): Phase =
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
        dietBreaks = dietBreaks.map(::breakToDomain),
        avgAdherencePct = avgAdherencePct,
        avgKcal = avgKcal,
        closeReason = closeReason,
    )

fun Phase.toSyncPhase(): SyncPhase =
    SyncPhase(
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
        dietBreaks = dietBreaks.map(::breakToSync),
        avgAdherencePct = avgAdherencePct,
        avgKcal = avgKcal,
        closeReason = closeReason,
    )

fun SyncCheckInLog.toDomain(): WeeklyCheckInLog =
    WeeklyCheckInLog(
        id = id,
        date = LocalDate.parse(date),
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
        guardrails = guardrails.map { GuardrailSnapshot(it.kind, it.level) },
    )

fun WeeklyCheckInLog.toSyncCheckIn(): SyncCheckInLog =
    SyncCheckInLog(
        id = id,
        date = date.toString(),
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
        guardrails = guardrails.map { SyncGuardrailSnapshot(it.kind, it.level) },
    )

private fun breakToDomain(b: SyncDietBreak): DietBreak =
    DietBreak(LocalDate.parse(b.startDate), b.plannedDays, b.endDate?.let(LocalDate::parse), b.preBreakKcal, b.reason)

private fun breakToSync(b: DietBreak): SyncDietBreak =
    SyncDietBreak(b.startDate.toString(), b.plannedDays, b.endDate?.toString(), b.preBreakKcal, b.reason)
