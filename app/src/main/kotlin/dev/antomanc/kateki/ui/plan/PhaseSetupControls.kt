package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.InverseCutPreset
import dev.antomanc.kateki.core.model.PhaseEngine
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhasePresets
import dev.antomanc.kateki.core.model.PhaseProjection
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.TrainingExperience
import dev.antomanc.kateki.ui.components.RateRuler
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.WeightRuler
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.abs

private const val PERCENT = 100.0
private const val PREVIEW_ID = "controls"
private const val MINI_CUT_MIN_WEEKS = 3
private const val MINI_CUT_MAX_WEEKS = 6
private val InverseStartRange = 0.50..1.20
private val InverseEndRange = 0.25..0.50
private val LinearCutRange = 0.25..1.00
private val MiniCutRange = 0.75..1.00

/** Strategy-specific controls for Phase Setup's second step (`Imposta`). */
@Composable
internal fun SetupControls(
    draft: PhaseSetupDraft,
    projection: PhaseProjection,
    plan: PlanUiState,
    actions: PlanActions,
    modifier: Modifier = Modifier,
) {
    val onDraft = actions.phases::onDraftChange
    Column(modifier) {
        Text(phaseName(draft.strategy), style = KatekiTheme.type.title, color = KatekiTheme.colors.ink)
        when (draft.strategy) {
            PhaseStrategy.INVERSE_CUT -> InverseCutControls(draft, projection, onDraft)
            PhaseStrategy.LINEAR_CUT -> LinearCutControls(draft, projection, onDraft)
            PhaseStrategy.MINI_CUT -> MiniCutControls(draft, onDraft)
            PhaseStrategy.DYNAMIC_MAINTENANCE -> MaintenanceControls(draft, onDraft)
            PhaseStrategy.LEAN_BULK, PhaseStrategy.MODERATE_BULK -> BulkControls(draft, plan, actions, onDraft)
        }
        val missingOptional = plan.settings.profile.experience == null || plan.settings.profile.bodyFatPct == null
        if (draft.kind == PhaseKind.CUT && missingOptional) {
            OptionalProfilePrompt(plan, actions)
        }
    }
}

@Composable
private fun ColumnScope.InverseCutControls(
    draft: PhaseSetupDraft,
    projection: PhaseProjection,
    onDraft: (PhaseSetupDraft) -> Unit,
) {
    val formats = rememberFormats()
    var customRates by remember(draft.strategy) { mutableStateOf(draft.preset == null) }
    CutGoalControls(draft, onDraft)
    FieldLabel(stringResource(R.string.setup_intensity))
    OptionPills(
        options = InverseCutPreset.entries.toImmutableList(),
        selected = draft.preset,
        label = { presetLabel(it) },
        onSelect = { preset ->
            customRates = false
            onDraft(draft.withPreset(preset))
        },
        tagPrefix = "setup_preset",
    )
    Hint(
        stringResource(
            R.string.setup_taper_summary,
            formats.decimal2(draft.startRatePct),
            formats.decimal2(draft.endRatePct),
        ),
        Modifier.padding(top = 6.dp),
    )
    TextAction(
        label = stringResource(if (customRates) R.string.setup_hide_custom else R.string.setup_custom_rates),
        tag = "setup_custom_rates",
        onClick = { customRates = !customRates },
        modifier = Modifier.padding(top = 2.dp),
    )
    if (customRates) {
        FieldLabel(stringResource(R.string.setup_rate_start, formats.decimal2(draft.startRatePct)))
        RateRuler(
            ratePct = draft.startRatePct,
            onRateChange = { next ->
                val clampedEnd = draft.endRatePct.coerceAtMost(next)
                onDraft(draft.copy(preset = null, startRatePct = next, endRatePct = clampedEnd))
            },
            accessibilityLabel = stringResource(R.string.setup_rate_start_cd),
            range = InverseStartRange,
            modifier = Modifier.testTag("setup_rate_start"),
        )
        FieldLabel(stringResource(R.string.setup_rate_end, formats.decimal2(draft.endRatePct)))
        RateRuler(
            ratePct = draft.endRatePct,
            onRateChange = { next ->
                val clamped = next.coerceAtMost(draft.startRatePct)
                onDraft(draft.copy(preset = null, endRatePct = clamped))
            },
            accessibilityLabel = stringResource(R.string.setup_rate_end_cd),
            range = InverseEndRange,
            modifier = Modifier.testTag("setup_rate_end"),
        )
    }
    if (projection.totalWeeks > PhaseSetupDraft.BREAK_OFFER_WEEKS || draft.breakEveryWeeks != null) {
        ScheduledBreakPicker(draft, onDraft)
    }
}

@Composable
private fun ColumnScope.LinearCutControls(
    draft: PhaseSetupDraft,
    projection: PhaseProjection,
    onDraft: (PhaseSetupDraft) -> Unit,
) {
    val formats = rememberFormats()
    CutGoalControls(draft, onDraft)
    FieldLabel(stringResource(R.string.setup_rate_linear, formats.decimal2(draft.startRatePct)))
    RateRuler(
        ratePct = draft.startRatePct,
        onRateChange = { next -> onDraft(draft.copy(startRatePct = next, endRatePct = next)) },
        accessibilityLabel = stringResource(R.string.setup_rate_linear_cd),
        range = LinearCutRange,
        modifier = Modifier.testTag("setup_rate_linear"),
    )
    val perWeek = draft.startWeightKg * draft.startRatePct / PERCENT
    Hint(weightString(R.string.plan_rate_kg, kg(perWeek, formats)), Modifier.padding(top = 4.dp))
    if (projection.totalWeeks > PhaseSetupDraft.BREAK_OFFER_WEEKS || draft.breakEveryWeeks != null) {
        ScheduledBreakPicker(draft, onDraft)
    }
}

@Composable
private fun ColumnScope.MiniCutControls(
    draft: PhaseSetupDraft,
    onDraft: (PhaseSetupDraft) -> Unit,
) {
    val formats = rememberFormats()
    FieldLabel(stringResource(R.string.setup_duration_label))
    OptionPills(
        options = (MINI_CUT_MIN_WEEKS..MINI_CUT_MAX_WEEKS).toList().toImmutableList(),
        selected = draft.weeks,
        label = { pluralStringResource(R.plurals.weeks, it, it) },
        onSelect = { onDraft(draft.copy(goal = CutGoal.DURATION, weeks = it)) },
        tagPrefix = "setup_mini_weeks",
    )
    FieldLabel(stringResource(R.string.setup_rate_linear, formats.decimal2(draft.startRatePct)))
    RateRuler(
        ratePct = draft.startRatePct,
        onRateChange = { next -> onDraft(draft.copy(startRatePct = next, endRatePct = next)) },
        accessibilityLabel = stringResource(R.string.setup_rate_linear_cd),
        range = MiniCutRange,
        modifier = Modifier.testTag("setup_rate_mini"),
    )
}

@Composable
private fun ColumnScope.CutGoalControls(
    draft: PhaseSetupDraft,
    onDraft: (PhaseSetupDraft) -> Unit,
) {
    val formats = rememberFormats()
    FieldLabel(stringResource(R.string.setup_goal_mode))
    SegmentedSwitch(
        segments =
            persistentListOf(
                Segment(stringResource(R.string.setup_goal_weight)),
                Segment(stringResource(R.string.setup_goal_weeks)),
            ),
        selectedIndex = if (draft.goal == CutGoal.TARGET_WEIGHT) 0 else 1,
        onSelect = { idx ->
            val mode = if (idx == 0) CutGoal.TARGET_WEIGHT else CutGoal.DURATION
            onDraft(draft.copy(goal = mode))
        },
        showCheck = false,
        modifier = Modifier.testTag("setup_cut_goal_mode"),
    )
    if (draft.goal == CutGoal.TARGET_WEIGHT) {
        val target = draft.targetWeightKg ?: draft.startWeightKg
        val delta = target - draft.startWeightKg
        val pct = if (draft.startWeightKg > 0.0) delta / draft.startWeightKg * PERCENT else 0.0
        FieldLabel(stringResource(R.string.setup_until))
        BodyWeightValue(
            target,
            { onDraft(draft.copy(targetWeightKg = it)) },
            weightString(
                R.string.setup_target_delta,
                kg1(target, formats),
                signedKg(delta, formats),
                formats.decimal(abs(pct)),
            ),
        )
        WeightRuler(
            weightKg = target,
            onWeightChange = { onDraft(draft.copy(targetWeightKg = it)) },
            accessibilityLabel = weightString(R.string.setup_target_weight_cd),
            modifier = Modifier.padding(top = 6.dp).testTag("setup_target_ruler"),
        )
    } else {
        IntField(
            label = stringResource(R.string.setup_duration_label),
            value = draft.weeks,
            range = PhaseSetupDraft.CUT_WEEKS_RANGE,
            onCommit = { it?.let { weeks -> onDraft(draft.copy(weeks = weeks)) } },
            suffix = stringResource(R.string.setup_weeks_suffix),
            modifier = Modifier.testTag("setup_weeks_field"),
        )
    }
}

@Composable
private fun ColumnScope.ScheduledBreakPicker(
    draft: PhaseSetupDraft,
    onDraft: (PhaseSetupDraft) -> Unit,
) {
    FieldLabel(stringResource(R.string.setup_scheduled_breaks))
    val options = listOf<Int?>(null) + PhaseSetupDraft.BREAK_EVERY_WEEKS
    OptionPills(
        options = options.toImmutableList(),
        selected = draft.breakEveryWeeks,
        label = { every ->
            if (every == null) {
                stringResource(R.string.setup_breaks_none)
            } else {
                stringResource(R.string.setup_breaks_every, every)
            }
        },
        onSelect = { onDraft(draft.copy(breakEveryWeeks = it)) },
        tagPrefix = "setup_breaks",
    )
    Hint(stringResource(R.string.setup_scheduled_breaks_body), Modifier.padding(top = 6.dp))
}

@Composable
private fun ColumnScope.MaintenanceControls(
    draft: PhaseSetupDraft,
    onDraft: (PhaseSetupDraft) -> Unit,
) {
    val formats = rememberFormats()
    val anchor = draft.targetWeightKg ?: draft.startWeightKg
    FieldLabel(stringResource(R.string.setup_anchor_weight))
    BodyWeightValue(anchor, { onDraft(draft.copy(targetWeightKg = it)) }, weightString(R.string.unit_kg, kg1(anchor, formats)))
    WeightRuler(
        weightKg = anchor,
        onWeightChange = { onDraft(draft.copy(targetWeightKg = it)) },
        accessibilityLabel = weightString(R.string.setup_anchor_weight_cd),
        modifier = Modifier.padding(top = 6.dp).testTag("setup_anchor_ruler"),
    )
    FieldLabel(stringResource(R.string.setup_band))
    OptionPills(
        options = PhasePresets.MAINTENANCE_BAND_PRESETS_PCT.toImmutableList(),
        selected = draft.bandPct,
        label = { stringResource(R.string.setup_band_value, formats.decimal2(it)) },
        onSelect = { onDraft(draft.copy(bandPct = it)) },
        tagPrefix = "setup_band",
    )
    val band = PhaseEngine.maintenanceBand(draft.toPhase(PREVIEW_ID, java.time.LocalDate.of(2026, 1, 1), null))
    band?.let {
        Hint(
            weightString(R.string.setup_band_range, kg1(it.lowKg, formats), kg1(it.highKg, formats)),
            Modifier.padding(top = 6.dp),
        )
    }
    Hint(stringResource(R.string.setup_maintenance_explain), Modifier.padding(top = 6.dp))
}

@Composable
private fun ColumnScope.BulkControls(
    draft: PhaseSetupDraft,
    plan: PlanUiState,
    actions: PlanActions,
    onDraft: (PhaseSetupDraft) -> Unit,
) {
    val formats = rememberFormats()
    FieldLabel(stringResource(R.string.plan_experience))
    OptionPills(
        options = TrainingExperience.entries.toImmutableList(),
        selected = draft.experience ?: plan.settings.profile.experience,
        label = { experienceLabel(it) },
        onSelect = { exp ->
            actions.onProfileChange(plan.settings.profile.copy(experience = exp))
            onDraft(draft.withExperience(exp))
        },
        tagPrefix = "setup_experience",
    )
    val perWeek = draft.startWeightKg * draft.startRatePct / PERCENT
    val surplus = PhaseEngine.dailyEnergyKcal(PhaseKind.BULK, draft.startRatePct, draft.startWeightKg).toInt()
    FieldLabel(stringResource(R.string.setup_bulk_rate_title))
    Hint(
        weightString(
            R.string.setup_bulk_rate_summary,
            formats.decimal2(draft.startRatePct),
            kg(perWeek, formats),
            formats.integer(surplus),
        ),
    )
    if (draft.strategy == PhaseStrategy.MODERATE_BULK) {
        Hint(stringResource(R.string.plan_warning_fast_gain), Modifier.padding(top = 6.dp), warning = true)
    }
    Spacer(Modifier.height(4.dp))
    FieldLabel(stringResource(R.string.setup_ceiling_weight))
    CommitNumberField(
        value = draft.targetWeightKg,
        format = { kg1(it, formats) },
        parse = { parseKg(it, formats.units.weight) },
        onCommit = { onDraft(draft.copy(targetWeightKg = it)) },
        label = stringResource(R.string.setup_ceiling_weight),
        decimal = true,
        allowEmpty = true,
        suffix = formats.units.weight.symbol,
        modifier = Modifier.testTag("setup_ceiling_weight"),
    )
}

@Composable
private fun ColumnScope.OptionalProfilePrompt(
    plan: PlanUiState,
    actions: PlanActions,
) {
    var open by remember { mutableStateOf(false) }
    TextAction(
        label = stringResource(R.string.setup_optional_profile),
        tag = "setup_optional_profile",
        onClick = { open = !open },
        modifier = Modifier.padding(top = 8.dp),
    )
    if (open) {
        OptionalBodyFields(plan.settings.profile, actions::onProfileChange)
    }
}
