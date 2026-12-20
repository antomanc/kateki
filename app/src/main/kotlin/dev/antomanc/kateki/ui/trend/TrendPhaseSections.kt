package dev.antomanc.kateki.ui.trend

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseEngine
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.WeeklyCheckInLog
import dev.antomanc.kateki.core.model.WeightTrendPoint
import dev.antomanc.kateki.ui.components.ChartDateRange
import dev.antomanc.kateki.ui.components.ChartWindow
import dev.antomanc.kateki.ui.components.DayDots
import dev.antomanc.kateki.ui.components.EnergyLane
import dev.antomanc.kateki.ui.components.EnergyLaneData
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.LocalInkHaptics
import dev.antomanc.kateki.ui.components.MaintenanceBand
import dev.antomanc.kateki.ui.components.MarginNote
import dev.antomanc.kateki.ui.components.PhaseBoundary
import dev.antomanc.kateki.ui.components.PhaseGlyph
import dev.antomanc.kateki.ui.components.PhaseTimeline
import dev.antomanc.kateki.ui.components.ProjectedWeight
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.SignalStrip
import dev.antomanc.kateki.ui.components.SignalStripRow
import dev.antomanc.kateki.ui.components.WeightCanvas
import dev.antomanc.kateki.ui.components.WeightCanvasData
import dev.antomanc.kateki.ui.components.WeightCanvasHeight
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.components.toSignalLevel
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import dev.antomanc.kateki.ui.plan.CheckInCard
import dev.antomanc.kateki.ui.plan.PhaseHeroState
import dev.antomanc.kateki.ui.plan.PlanSummaryRow
import dev.antomanc.kateki.ui.plan.PlanUiState
import dev.antomanc.kateki.ui.plan.checkInLine
import dev.antomanc.kateki.ui.plan.guardrailNote
import dev.antomanc.kateki.ui.plan.kg1
import dev.antomanc.kateki.ui.plan.phaseBadge
import dev.antomanc.kateki.ui.plan.phaseName
import dev.antomanc.kateki.ui.plan.unbroken
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

private const val FOUR_WEEKS_DAYS = 27L
private const val SIX_MONTHS_DAYS = 179L
private const val PROJECTION_WEEKS_AHEAD = 6
private const val DAYS_IN_WEEK = 7
private const val SIGNAL_WEEKS = 8

private enum class ChartRange { FOUR_WEEKS, PHASE, SIX_MONTHS }

/**
 * The Andamento phase hero: mono eyebrow, 64sp Display numeral for progress/countdown,
 * weekly `PhaseTimeline`, current pace and check-in trigger. Falls back cleanly when no phase is active.
 */
@Composable
internal fun TrendPhaseHero(
    plan: TrendPlan,
    modifier: Modifier = Modifier,
) {
    val state = plan.state
    val hero = state.hero
    if (hero is PhaseHeroState.NoPhase) {
        Column(modifier) {
            PlanSummaryRow(state, plan.onOpen)
            if (state.isGuided) {
                Spacer(Modifier.height(10.dp))
                InkButton(
                    label = stringResource(R.string.plan_start_phase),
                    onClick = plan.actions.phases::onOpenPhaseSetup,
                    kind = InkButtonKind.SECONDARY,
                    modifier = Modifier.testTag("trend_start_phase"),
                )
            }
            CheckInCard(state, plan.actions, Modifier.padding(top = 8.dp))
        }
        return
    }
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val openLabel = stringResource(R.string.plan_open)
    Column(modifier.fillMaxWidth().testTag("trend_phase_hero")) {
        Row(
            Modifier
                .fillMaxWidth()
                .pressScale(onClickLabel = openLabel, onClick = plan.onOpen)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(heroEyebrow(hero), style = type.label, color = colors.inkSecondary)
                HeroBigFigure(hero, formats, Modifier.padding(top = 4.dp))
            }
            Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
        }
        if (hero is PhaseHeroState.OnBreak) {
            DayDots(
                completedDays = hero.day,
                totalDays = hero.totalDays,
                description = stringResource(R.string.diet_break_progress, hero.day, hero.totalDays),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        state.timeline?.let { timeline ->
            PhaseTimeline(
                totalWeeks = timeline.totalWeeks,
                currentWeek = timeline.currentWeek,
                dietBreakWeeks = timeline.dietBreakWeeks,
                description = stringResource(R.string.plan_timeline_cd, timeline.currentWeek + 1, timeline.totalWeeks),
                nextPhaseLabel = timeline.next?.let { phaseBadge(it) },
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        heroDetailLine(hero, formats)?.let { detail ->
            Text(detail, style = type.small, color = colors.ink, modifier = Modifier.padding(top = 10.dp))
        }
        val todayKcal = formats.integer(state.todayTargets.targets.kcal)
        val checkLine = checkInLine(state.checkIn, formats, state.today)
        Text(
            stringResource(R.string.trend_hero_footer, todayKcal, checkLine),
            style = type.small,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (state.checkIn is CheckInStatus.Due || (state.checkInDue && state.phaseCheckIn != null)) {
            Spacer(Modifier.height(12.dp))
            InkButton(
                label = stringResource(R.string.trend_open_checkin),
                onClick = plan.actions.phases::onOpenCheckIn,
                kind = InkButtonKind.PRIMARY,
                modifier = Modifier.testTag("trend_open_checkin"),
            )
        }
    }
}

@Composable
private fun HeroBigFigure(
    hero: PhaseHeroState,
    formats: Formats,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val (big, unit) =
        when (hero) {
            PhaseHeroState.NoPhase -> {
                "" to ""
            }

            is PhaseHeroState.Cutting -> {
                val moved = hero.changeKg?.let { signedOneDecimal(it, formats) } ?: "0,0"
                val ofGoal =
                    hero.goalChangeKg
                        ?.let {
                            unbroken(
                                "${formats.units.weight.symbol} " + weightString(R.string.trend_hero_of_kg, kg1(abs(it), formats)),
                            )
                        }
                        ?: formats.units.weight.symbol
                moved to ofGoal
            }

            is PhaseHeroState.OnBreak -> {
                val left = (hero.totalDays - hero.day).coerceAtLeast(0)
                left.toString() to pluralStringResource(R.plurals.days_only, left)
            }

            is PhaseHeroState.Maintaining -> {
                val weight = hero.trendKg?.let { kg1(it, formats) } ?: "—"
                val status =
                    when (hero.insideBand) {
                        true -> unbroken("${formats.units.weight.symbol} · " + stringResource(R.string.trend_band_inside))
                        false -> unbroken("${formats.units.weight.symbol} · " + stringResource(R.string.trend_band_outside))
                        null -> formats.units.weight.symbol
                    }
                weight to status
            }

            is PhaseHeroState.Bulking -> {
                val moved = hero.changeKg?.let { signedOneDecimal(it, formats) } ?: "+0,0"
                val ceiling =
                    hero.ceilingKg
                        ?.let {
                            unbroken(
                                "${formats.units.weight.symbol} · " + weightString(R.string.trend_hero_ceiling, kg1(it, formats)),
                            )
                        }
                        ?: formats.units.weight.symbol
                moved to ceiling
            }
        }
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(big, style = type.displayWide, color = colors.ink, modifier = Modifier.alignBy(LastBaseline))
        if (unit.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(unit, style = type.small, color = colors.inkSecondary, modifier = Modifier.alignBy(LastBaseline))
        }
    }
}

@Composable
private fun heroEyebrow(hero: PhaseHeroState): String =
    when (hero) {
        PhaseHeroState.NoPhase -> {
            ""
        }

        is PhaseHeroState.Cutting -> {
            val badge = phaseBadge(hero.phase.strategy)
            val week =
                hero.totalWeeks?.let { stringResource(R.string.phase_week_of, hero.week, it) }
                    ?: stringResource(R.string.phase_week_only, hero.week)
            "$badge · ${week.uppercase()}"
        }

        is PhaseHeroState.OnBreak -> {
            stringResource(R.string.trend_break_eyebrow, hero.day, hero.totalDays)
        }

        is PhaseHeroState.Maintaining -> {
            "${phaseBadge(hero.phase.strategy)} · ${stringResource(R.string.phase_week_only, hero.week).uppercase()}"
        }

        is PhaseHeroState.Bulking -> {
            "${phaseBadge(hero.phase.strategy)} · ${stringResource(R.string.phase_week_only, hero.week).uppercase()}"
        }
    }

@Composable
private fun heroDetailLine(
    hero: PhaseHeroState,
    formats: Formats,
): String? =
    when (hero) {
        is PhaseHeroState.Cutting -> {
            if (hero.phase.strategy == PhaseStrategy.INVERSE_CUT) {
                stringResource(
                    R.string.trend_taper_line,
                    formats.decimal2(hero.ratePct),
                    formats.decimal2(hero.phase.endRatePct),
                )
            } else {
                stringResource(R.string.trend_pace_line, formats.decimal2(hero.ratePct))
            }
        }

        is PhaseHeroState.OnBreak -> {
            stringResource(R.string.diet_break_resume_note, unbroken(formats.dayMonth(hero.resumeDate)))
        }

        is PhaseHeroState.Maintaining -> {
            hero.band?.let { band ->
                weightString(R.string.setup_band_range, kg1(band.lowKg, formats), kg1(band.highKg, formats))
            }
        }

        is PhaseHeroState.Bulking -> {
            stringResource(R.string.trend_bulk_pace_line, formats.decimal2(hero.ratePct))
        }

        PhaseHeroState.NoPhase -> {
            null
        }
    }

/** Guardrails: collapsed reassuring check when clear, or actionable `MarginNote` list when any fire. */
@Composable
internal fun TrendGuardrailsSection(
    plan: TrendPlan,
    modifier: Modifier = Modifier,
) {
    val report = plan.state.guardrails
    val flows = plan.actions.phases
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    var expanded by rememberSaveable { mutableStateOf(false) }

    Column(modifier.fillMaxWidth().testTag("trend_guardrails")) {
        if (report.allClear) {
            val label = stringResource(R.string.trend_guardrails_clear, report.totalChecks)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .pressScale(onClickLabel = label) { expanded = !expanded }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(InkIcons.Check, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(8.dp))
                Text(label, style = type.small, color = colors.inkSecondary, modifier = Modifier.weight(1f))
                Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
            }
            if (expanded) {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    GuardrailSummaryCheck(stringResource(R.string.trend_check_duration))
                    GuardrailSummaryCheck(stringResource(R.string.trend_check_loss))
                    GuardrailSummaryCheck(stringResource(R.string.trend_check_adaptation))
                    GuardrailSummaryCheck(stringResource(R.string.trend_check_energy))
                    GuardrailSummaryCheck(stringResource(R.string.trend_check_fat))
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                report.active.forEach { guardrail ->
                    MarginNote(
                        note = guardrailNote(guardrail),
                        onPrimaryAction = { flows.onGuardrailAction(guardrail) },
                        onWhy = { flows.onOpenGuardrail(guardrail) },
                        onDismiss = { flows.onDismissGuardrail(guardrail) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GuardrailSummaryCheck(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("✓", style = KatekiTheme.type.label, color = KatekiTheme.colors.inkSecondary)
        Spacer(Modifier.width(8.dp))
        Text(label, style = KatekiTheme.type.small, color = KatekiTheme.colors.inkSecondary)
    }
}

/** Weight curve (`WeightCanvas`) + aligned calorie lane (`EnergyLane`) with range switch and shared scrub readout. */
@Composable
internal fun TrendWeightAndEnergySection(
    state: TrendUiState,
    snapshot: MetabolicSnapshot,
    plan: PlanUiState,
    modifier: Modifier = Modifier,
    canvasHeight: Dp = WeightCanvasHeight,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val hasPhase = plan.phase != null
    val availableRanges =
        remember(hasPhase) {
            if (hasPhase) {
                listOf(
                    ChartRange.FOUR_WEEKS,
                    ChartRange.PHASE,
                    ChartRange.SIX_MONTHS,
                )
            } else {
                listOf(ChartRange.FOUR_WEEKS, ChartRange.SIX_MONTHS)
            }
        }
    var rangeChoice by rememberSaveable { mutableStateOf(ChartRange.FOUR_WEEKS) }
    val activeChoice = if (rangeChoice in availableRanges) rangeChoice else ChartRange.FOUR_WEEKS

    val points =
        remember(state.allTrendPoints, snapshot.trendPoints) {
            if (state.allTrendPoints.isNotEmpty()) state.allTrendPoints else snapshot.trendPoints.toImmutableList()
        }

    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.trend_weight_section),
                style = type.sectionItalic,
                color = colors.ink,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            SegmentedSwitch(
                segments = availableRanges.map { Segment(rangeLabel(it)) }.toImmutableList(),
                selectedIndex = availableRanges.indexOf(activeChoice),
                onSelect = { rangeChoice = availableRanges[it] },
                showCheck = false,
                modifier = Modifier.testTag("trend_range_switch"),
            )
        }
        Spacer(Modifier.height(8.dp))
        if (points.size < 2) {
            Text(stringResource(R.string.trend_chart_empty), style = type.small, color = colors.inkSecondary)
            return@Column
        }

        val chartRange = computeChartRange(activeChoice, state.today, points, plan.phase)
        val visiblePoints =
            remember(points, chartRange) {
                points
                    .filter {
                        !it.date.isBefore(chartRange.start) &&
                            !it.date.isAfter(chartRange.end)
                    }.toImmutableList()
            }
        var selectedDate by remember(chartRange) { mutableStateOf<LocalDate?>(null) }
        val haptics = LocalInkHaptics.current
        val selectWeighIn = { picked: LocalDate ->
            changedWeighIn(visiblePoints, selectedDate, picked)?.let {
                selectedDate = it
                haptics.tick()
            }
            Unit
        }

        val readoutPoint = nearestPoint(visiblePoints, selectedDate) ?: visiblePoints.lastOrNull()
        readoutPoint?.let { pt ->
            val intakeKcal = state.dailyIntakes.firstOrNull { it.date == pt.date }?.kcal
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formats.dayMonth(pt.date),
                    style = type.label,
                    color = colors.ink,
                    modifier = Modifier.testTag("trend_readout_date"),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    weightString(R.string.trend_chart_readout, formats.kilograms(pt.rawKg), formats.kilograms(pt.ewmaKg)),
                    style = type.label,
                    color = colors.inkSecondary,
                    modifier = Modifier.weight(1f),
                )
                intakeKcal?.let { kcal ->
                    Text(
                        stringResource(R.string.unit_kcal, formats.integer(kcal)),
                        style = type.label,
                        color = colors.inkSecondary,
                    )
                }
            }
        }

        val canvasData = buildWeightCanvasData(chartRange, visiblePoints, state, plan, activeChoice)
        WeightCanvas(
            data = canvasData,
            selectedDate = readoutPoint?.date,
            onSelectDate = selectWeighIn,
            description = stringResource(R.string.trend_chart_cd, visiblePoints.size),
            height = canvasHeight,
            modifier = Modifier.testTag("trend_chart"),
        )
        if (state.dailyIntakes.isNotEmpty() || state.kcalSteps.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            EnergyLane(
                data = EnergyLaneData(chartRange, state.kcalSteps, state.dailyIntakes),
                selectedDate = readoutPoint?.date,
                onSelectDate = selectWeighIn,
                description = stringResource(R.string.trend_energy_lane_cd),
                modifier = Modifier.testTag("trend_energy_lane"),
            )
        }
    }
}

@Composable
private fun rangeLabel(range: ChartRange): String =
    stringResource(
        when (range) {
            ChartRange.FOUR_WEEKS -> R.string.trend_range_4w
            ChartRange.PHASE -> R.string.trend_range_phase
            ChartRange.SIX_MONTHS -> R.string.trend_range_6m
        },
    )

private fun computeChartRange(
    choice: ChartRange,
    today: LocalDate,
    points: List<WeightTrendPoint>,
    phase: Phase?,
): ChartDateRange {
    val first = points.first().date
    val last = points.last().date
    return when (choice) {
        ChartRange.FOUR_WEEKS -> {
            val start = maxOf(today.minusDays(FOUR_WEEKS_DAYS), first)
            ChartDateRange(start, maxOf(last, start.plusDays(1)))
        }

        ChartRange.PHASE -> {
            val start = phase?.startDate ?: maxOf(today.minusDays(FOUR_WEEKS_DAYS), first)
            val end = maxOf(today.plusWeeks(PROJECTION_WEEKS_AHEAD.toLong()), last)
            ChartDateRange(start, end)
        }

        ChartRange.SIX_MONTHS -> {
            val start = maxOf(today.minusDays(SIX_MONTHS_DAYS), first)
            ChartDateRange(start, maxOf(last, start.plusDays(1)))
        }
    }
}

@Composable
private fun buildWeightCanvasData(
    range: ChartDateRange,
    visiblePoints: ImmutableList<WeightTrendPoint>,
    state: TrendUiState,
    plan: PlanUiState,
    choice: ChartRange,
): WeightCanvasData {
    val phase = plan.phase
    val projection =
        if (choice == ChartRange.PHASE && plan.projection != null) {
            plan.projection.points
                .filterNot { it.isMaintenanceTail }
                .filter { !it.date.isAfter(range.end) }
                .map { ProjectedWeight(it.date, it.projectedWeightKg, it.lowWeightKg, it.highWeightKg) }
                .toImmutableList()
        } else {
            persistentListOf()
        }
    val band =
        phase
            ?.takeIf { it.kind == PhaseKind.MAINTAIN }
            ?.let { active ->
                PhaseEngine.maintenanceBand(active)?.let { MaintenanceBand(it.lowKg, it.highKg, active.startDate) }
            }
    val settling = stringResource(R.string.trend_grace_label)
    val breaks =
        state.allPhases
            .flatMap { p ->
                p.dietBreaks.map { db ->
                    val end = db.endDate ?: db.plannedEndDate
                    ChartWindow(db.startDate, end, label = settling.takeIf { plan.inGraceWindow && db.isActiveOn(state.today) })
                }
            }.toImmutableList()
    val boundaries =
        state.allPhases
            .filter { !it.startDate.isBefore(range.start) && !it.startDate.isAfter(range.end) }
            .map { PhaseBoundary(it.startDate, phaseBadge(it.strategy)) }
            .toImmutableList()
    return WeightCanvasData(
        range = range,
        points = visiblePoints,
        projection = projection,
        targetWeightKg = phase?.targetWeightKg?.takeIf { phase.kind != PhaseKind.MAINTAIN },
        maintenanceBand = band,
        dietBreaks = breaks,
        phaseBoundaries = boundaries,
    )
}

internal fun changedWeighIn(
    points: List<WeightTrendPoint>,
    selected: LocalDate?,
    picked: LocalDate,
): LocalDate? = nearestPoint(points, picked)?.date?.takeUnless { it == nearestPoint(points, selected)?.date }

private fun nearestPoint(
    points: List<WeightTrendPoint>,
    date: LocalDate?,
): WeightTrendPoint? {
    if (date == null || points.isEmpty()) return points.lastOrNull()
    return points.minByOrNull { abs(ChronoUnit.DAYS.between(it.date, date)) }
}

/** 8-week biofeedback matrix (`Come stai`). */
@Composable
internal fun TrendBiofeedbackSection(
    plan: PlanUiState,
    modifier: Modifier = Modifier,
) {
    val logs = plan.checkInLogs
    if (logs.isEmpty()) return
    val recent = remember(logs) { logs.take(SIGNAL_WEEKS).reversed().toImmutableList() }
    val showCycle = plan.settings.profile.sex == Sex.FEMALE || recent.any { it.biofeedback.cycle != null }
    val rows =
        buildList {
            add(signalRow(stringResource(R.string.signal_energy), recent) { it.biofeedback.energy })
            add(signalRow(stringResource(R.string.signal_sleep), recent) { it.biofeedback.sleep })
            add(signalRow(stringResource(R.string.signal_hunger), recent) { it.biofeedback.hunger })
            add(signalRow(stringResource(R.string.signal_training), recent) { it.biofeedback.training })
            if (showCycle) {
                add(signalRow(stringResource(R.string.signal_cycle), recent) { it.biofeedback.cycle?.toSignalLevel() })
            }
        }.toImmutableList()
    Column(modifier.fillMaxWidth().testTag("trend_biofeedback")) {
        Text(
            stringResource(R.string.trend_biofeedback_section),
            style = KatekiTheme.type.sectionItalic,
            color = KatekiTheme.colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        SignalStrip(rows = rows)
    }
}

@Composable
private fun signalRow(
    label: String,
    logs: ImmutableList<WeeklyCheckInLog>,
    pick: (WeeklyCheckInLog) -> dev.antomanc.kateki.core.model.SignalLevel?,
): SignalStripRow =
    SignalStripRow(
        label = label,
        signals = logs.map(pick).toImmutableList(),
        description = stringResource(R.string.trend_signal_cd, label, logs.count { pick(it) != null }),
    )

/** Expandable archive of completed phases (`Fasi passate`). */
@Composable
internal fun TrendPastPhasesSection(
    history: ImmutableList<Phase>,
    modifier: Modifier = Modifier,
) {
    if (history.isEmpty()) return
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    var open by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.trend_past_phases, history.size)
    Column(modifier.fillMaxWidth().testTag("trend_past_phases")) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .pressScale(onClickLabel = title) { open = !open }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = type.body, color = colors.ink, modifier = Modifier.weight(1f))
            Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
        }
        if (open) {
            history.forEachIndexed { index, phase ->
                if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
                PastPhaseRow(phase, formats)
            }
        }
    }
}

@Composable
private fun PastPhaseRow(
    phase: Phase,
    formats: Formats,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val endDate = phase.endDate ?: phase.startDate
    val weeks = (ChronoUnit.DAYS.between(phase.startDate, endDate).toInt() / DAYS_IN_WEEK).coerceAtLeast(1)
    val startKg = phase.startWeightKg
    val endKg = phase.endWeightKg
    val weightSummary =
        if (startKg != null &&
            endKg != null
        ) {
            "${kg1(startKg, formats)} → ${kg1(endKg, formats)} ${formats.units.weight.symbol}"
        } else {
            null
        }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        PhaseGlyph(phase.strategy, Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(phaseName(phase.strategy), style = type.body, color = colors.ink)
            Text(
                listOfNotNull(
                    "${formats.dayMonth(phase.startDate)} – ${formats.dayMonth(endDate)}",
                    pluralStringResource(R.plurals.weeks, weeks, weeks),
                    weightSummary,
                ).joinToString(" · "),
                style = type.small,
                color = colors.inkSecondary,
            )
        }
    }
}

private fun signedOneDecimal(
    value: Double,
    formats: Formats,
): String = if (value < 0.0) "−" + kg1(abs(value), formats) else "+" + kg1(value, formats)
