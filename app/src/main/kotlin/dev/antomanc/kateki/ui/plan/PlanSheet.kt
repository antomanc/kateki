package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseEngine
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhasePresets
import dev.antomanc.kateki.core.model.PlanMode
import dev.antomanc.kateki.core.model.PlanSettings
import dev.antomanc.kateki.core.model.TdeeConfidence
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.ui.components.PhaseGlyph
import dev.antomanc.kateki.ui.components.PhaseTimeline
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.WeightRuler
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet

private val SheetGutter = 22.dp
private val KcalRange = 1200..6000
private val ProteinRange = 20..400
private val FatRange = 20..300

/**
 * The plan sheet, opened from the hero's target or the phase hero in Trend: active phase first,
 * then today's numbers, phase-aware macros, body profile, training split and check-in day.
 */
@Composable
fun PlanSheetContent(
    state: PlanUiState,
    actions: PlanActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = SheetGutter)
            .padding(top = 6.dp, bottom = 24.dp)
            .testTag("plan_sheet"),
    ) {
        Text(
            stringResource(R.string.plan_title),
            style = KatekiTheme.type.titleItalic,
            color = KatekiTheme.colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        PlanHeadline(state, Modifier.padding(top = 10.dp))

        if (state.isGuided) {
            SheetSection(stringResource(R.string.plan_phase_section))
            ActivePhaseSection(state, actions)
        }

        SheetSection(stringResource(R.string.plan_mode))
        ModeSwitch(state.isGuided) { guided -> actions.onModeChange(if (guided) PlanMode.COLLABORATIVE else PlanMode.MANUAL) }
        Hint(
            stringResource(if (state.isGuided) R.string.plan_mode_guided_body else R.string.plan_mode_manual_body),
            Modifier.padding(top = 8.dp),
        )

        if (!state.isGuided || state.phase == null) {
            SheetSection(stringResource(R.string.plan_goal))
            GoalFields(state.settings.goal, state.weightKg, actions::onGoalChange)
        }

        SheetSection(stringResource(R.string.plan_macros_title))
        MacroFields(state, actions)

        SheetSection(stringResource(R.string.plan_body))
        Hint(stringResource(R.string.plan_body_body))
        FieldLabel(stringResource(R.string.plan_weight))
        val formats = rememberFormats()
        Text(
            state.weightKg?.let { weightString(R.string.plan_weight_from_log, kg1(it, formats)) }
                ?: stringResource(R.string.plan_weight_none),
            style = KatekiTheme.type.small,
            color = KatekiTheme.colors.ink,
        )
        ProfileFields(state.settings.profile, state.today, actions::onProfileChange)
        Expenditure(state, Modifier.padding(top = 12.dp))

        SheetSection(stringResource(R.string.plan_training))
        TrainingFields(state, actions::onTrainingChange)

        if (state.isGuided) {
            SheetSection(stringResource(R.string.plan_check_in_day))
            WeekdayPicker(
                selected = persistentSetOf(state.settings.checkInDay),
                onToggle = actions::onCheckInDayChange,
                tagPrefix = "plan_check_in_day",
                single = true,
            )
            Hint(checkInLine(state.checkIn, formats, state.today), Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun ActivePhaseSection(
    state: PlanUiState,
    actions: PlanActions,
) {
    val phase = state.phase
    if (phase == null) {
        Column {
            Hint(stringResource(R.string.plan_phase_empty))
            Spacer(Modifier.height(12.dp))
            WideInkButton(stringResource(R.string.plan_start_phase), "plan_start_phase", actions.phases::onOpenPhaseSetup)
        }
        return
    }
    val formats = rememberFormats()
    Column(Modifier.testTag("plan_active_phase")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PhaseGlyph(phase.strategy, Modifier.padding(end = 12.dp))
            Column(Modifier.weight(1f)) {
                Text(phaseName(phase.strategy), style = KatekiTheme.type.title, color = KatekiTheme.colors.ink)
                Text(
                    phaseStatusSubtitle(state.hero, formats),
                    style = KatekiTheme.type.small,
                    color = KatekiTheme.colors.inkSecondary,
                )
            }
        }
        state.timeline?.let { timeline ->
            PhaseTimeline(
                totalWeeks = timeline.totalWeeks,
                currentWeek = timeline.currentWeek,
                dietBreakWeeks = timeline.dietBreakWeeks,
                description = stringResource(R.string.plan_timeline_cd, timeline.currentWeek + 1, timeline.totalWeeks),
                nextPhaseLabel = timeline.next?.let { phaseBadge(it) },
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        if (phase.kind == PhaseKind.MAINTAIN) {
            InlineMaintenanceEditor(phase, state.weightKg, actions.phases::onMaintenanceChange)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WideInkButton(
                label = stringResource(R.string.plan_change_phase),
                tag = "plan_change_phase",
                onClick = actions.phases::onOpenPhaseSetup,
                primary = false,
                modifier = Modifier.weight(1f),
            )
            if (phase.kind == PhaseKind.CUT) {
                val running = phase.isOnDietBreak(state.today)
                WideInkButton(
                    label = stringResource(if (running) R.string.diet_break_manage else R.string.diet_break_open),
                    tag = "plan_diet_break",
                    onClick = actions.phases::onOpenDietBreak,
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.InlineMaintenanceEditor(
    phase: Phase,
    weightKg: Double?,
    onChange: (Double, Double) -> Unit,
) {
    val formats = rememberFormats()
    val anchor = phase.targetWeightKg ?: phase.startWeightKg ?: weightKg ?: return
    val bandPct = phase.bandPct ?: PhasePresets.DEFAULT_MAINTENANCE_BAND_PCT
    FieldLabel(stringResource(R.string.setup_anchor_weight))
    BodyWeightValue(anchor, { onChange(it, bandPct) }, weightString(R.string.unit_kg, kg1(anchor, formats)))
    WeightRuler(
        weightKg = anchor,
        onWeightChange = { onChange(it, bandPct) },
        accessibilityLabel = weightString(R.string.setup_anchor_weight_cd),
        modifier = Modifier.padding(top = 6.dp).testTag("plan_maintenance_anchor"),
    )
    FieldLabel(stringResource(R.string.setup_band))
    OptionPills(
        options = PhasePresets.MAINTENANCE_BAND_PRESETS_PCT.toImmutableList(),
        selected = bandPct,
        label = { stringResource(R.string.setup_band_value, formats.decimal2(it)) },
        onSelect = { onChange(anchor, it) },
        tagPrefix = "plan_maintenance_band",
    )
    PhaseEngine.maintenanceBand(phase)?.let { band ->
        Hint(
            weightString(R.string.setup_band_range, kg1(band.lowKg, formats), kg1(band.highKg, formats)),
            Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun phaseStatusSubtitle(
    hero: PhaseHeroState,
    formats: dev.antomanc.kateki.ui.format.Formats,
): String =
    when (hero) {
        PhaseHeroState.NoPhase -> {
            ""
        }

        is PhaseHeroState.Cutting -> {
            val weekText =
                hero.totalWeeks?.let { stringResource(R.string.phase_week_of, hero.week, it) }
                    ?: stringResource(R.string.phase_week_only, hero.week)
            "$weekText · ${stringResource(R.string.unit_percent_week, formats.decimal2(hero.ratePct))}"
        }

        is PhaseHeroState.OnBreak -> {
            val remaining = (hero.totalDays - hero.day).coerceAtLeast(0)
            stringResource(
                R.string.diet_break_subtitle,
                hero.day,
                hero.totalDays,
                pluralStringResource(R.plurals.days, remaining, remaining),
            )
        }

        is PhaseHeroState.Maintaining -> {
            hero.band?.let { band ->
                weightString(R.string.setup_band_range, kg1(band.lowKg, formats), kg1(band.highKg, formats))
            } ?: stringResource(R.string.phase_week_only, hero.week)
        }

        is PhaseHeroState.Bulking -> {
            val weekText = stringResource(R.string.phase_week_only, hero.week)
            "$weekText · +${stringResource(R.string.unit_percent_week, formats.decimal2(hero.ratePct))}"
        }
    }

@Composable
private fun SheetSection(title: String) {
    Column(Modifier.padding(top = 22.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(KatekiTheme.colors.hairline))
        Text(
            title,
            style = KatekiTheme.type.sectionItalic,
            color = KatekiTheme.colors.ink,
            modifier = Modifier.padding(top = 18.dp, bottom = 10.dp).semantics { heading() },
        )
    }
}

/** Guided: protein per kg and a style (auto-derived from the phase unless hand-edited). Manual: kcal, protein and fat typed. */
@Composable
private fun MacroFields(
    state: PlanUiState,
    actions: PlanActions,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    val formats = rememberFormats()
    val average = state.budget.average
    if (state.isGuided) {
        state.phase?.let { activePhase ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (state.settings.autoMacros) {
                    MonoBadge(stringResource(R.string.plan_macros_auto_badge, kindBadge(activePhase.kind)))
                } else {
                    Hint(stringResource(R.string.plan_macros_custom))
                    TextAction(
                        label = stringResource(R.string.plan_macros_restore),
                        tag = "plan_macros_restore",
                        onClick = actions::onRestoreAutoMacros,
                    )
                }
            }
        }
        FieldLabel(weightString(R.string.plan_protein_per_kg))
        OptionPills(
            options = PlanSettings.PROTEIN_PRESETS.toImmutableList(),
            selected = state.settings.proteinPerKg,
            label = { stringResource(R.string.plan_protein_value, formats.decimal2(it * formats.units.weight.kilograms)) },
            onSelect = actions::onProteinPerKgChange,
            tagPrefix = "plan_protein",
        )
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IntField(
                label = stringResource(R.string.target_kcal),
                value = average.kcal,
                range = KcalRange,
                onCommit = { it?.let(actions::onManualKcalChange) },
                modifier = Modifier.weight(1f).testTag("plan_kcal"),
            )
            IntField(
                label = stringResource(R.string.target_protein),
                value = average.protein,
                range = ProteinRange,
                onCommit = { it?.let(actions::onManualProteinChange) },
                modifier = Modifier.weight(1f).testTag("plan_protein"),
            )
            IntField(
                label = stringResource(R.string.target_fat),
                value = average.fat,
                range = FatRange,
                onCommit = { it?.let(actions::onManualFatChange) },
                modifier = Modifier.weight(1f).testTag("plan_fat"),
            )
        }
    }
    FieldLabel(stringResource(R.string.plan_style))
    StyleSwitch(state.settings.macroStyle, actions::onMacroStyleChange)
    Hint(stringResource(R.string.plan_carbs_rest, average.carbs), Modifier.padding(top = 8.dp))
}

/** What the estimate of daily expenditure rests on. */
@Composable
private fun Expenditure(
    state: PlanUiState,
    modifier: Modifier = Modifier,
) {
    val formats = rememberFormats()
    val adaptive = state.estimatedTdee
    val text =
        when {
            adaptive != null && state.confidence != TdeeConfidence.INSUFFICIENT -> {
                val confidence =
                    stringResource(
                        if (state.confidence == TdeeConfidence.CONFIDENT) R.string.trend_confidence_high else R.string.trend_confidence_low,
                    )
                stringResource(R.string.plan_expenditure_adaptive, formats.integer(adaptive), confidence.lowercase())
            }

            state.profileTdee != null -> {
                stringResource(R.string.plan_expenditure_profile, formats.integer(state.profileTdee))
            }

            else -> {
                stringResource(R.string.plan_expenditure_none)
            }
        }
    Hint(text, modifier)
}

/** On or off, which days, how much more on them, and what that makes each kind of day. */
@Composable
private fun TrainingFields(
    state: PlanUiState,
    onChange: (TrainingChange) -> Unit,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    val split = state.budget.training
    val formats = rememberFormats()
    Hint(stringResource(R.string.plan_training_body))
    SegmentedSwitch(
        segments = persistentListOf(Segment(stringResource(R.string.health_off)), Segment(stringResource(R.string.health_on))),
        selectedIndex = if (split.enabled) 1 else 0,
        onSelect = { onChange(TrainingChange.Enabled(it == 1)) },
        showCheck = false,
        modifier = Modifier.padding(top = 10.dp).testTag("plan_training_switch"),
    )
    if (!split.enabled) return@Column
    FieldLabel(stringResource(R.string.day_kind_training))
    WeekdayPicker(
        selected = split.days.toImmutableSet(),
        onToggle = { day -> onChange(TrainingChange.ToggleDay(day)) },
        tagPrefix = "plan_training_day",
    )
    FieldLabel(stringResource(R.string.plan_training_bonus))
    OptionPills(
        options = TrainingSplit.BONUS_PRESETS_PCT.toImmutableList(),
        selected = split.bonusPct,
        label = { stringResource(R.string.plan_bonus_value, it) },
        onSelect = { onChange(TrainingChange.Bonus(it)) },
        tagPrefix = "plan_bonus",
    )
    Hint(
        stringResource(
            R.string.plan_training_split,
            formats.integer(state.budget.targetsFor(DayKind.TRAINING).kcal),
            formats.integer(state.budget.targetsFor(DayKind.REST).kcal),
        ),
        Modifier.padding(top = 8.dp),
    )
}
