package dev.antomanc.kateki.ui.plan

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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.ActivityLevel
import dev.antomanc.kateki.core.model.BodyProfile
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.GoalDirection
import dev.antomanc.kateki.core.model.PlanGoal
import dev.antomanc.kateki.core.model.Sex
import dev.antomanc.kateki.core.model.Stature
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrainingExperience
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import dev.antomanc.kateki.ui.shared.pigmentMacroLetters
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalDate

private const val MIN_AGE = 14
private const val OLDEST_BIRTH_YEAR = 1920

private val BodyFatRange = 3.0..65.0

/**
 * The plan in one glance: the day's kcal as a numeral, its macros, the goal with its projected
 * date, and any warning.
 */
@Composable
internal fun PlanHeadline(
    state: PlanUiState,
    modifier: Modifier = Modifier,
    targets: Targets = state.todayTargets.targets,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            OdometerNumber(targets.kcal, type.headline, colors.ink, Modifier.alignByBaseline())
            Spacer(Modifier.width(8.dp))
            val unit =
                state.todayTargets.kind?.let { kind -> stringResource(R.string.plan_unit_kind, dayKindLabel(kind).lowercase()) }
                    ?: stringResource(R.string.plan_unit_day)
            Text(unit, style = type.small, color = colors.inkSecondary, modifier = Modifier.alignByBaseline())
        }
        Text(
            pigmentMacroLetters(macrosLine(targets)),
            style = type.macro,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        val goal = goalLine(state.settings.goal, state.weeklyRateKg, formats)
        val projection =
            state.projectedDate?.let { date ->
                val target = state.settings.goal.targetWeightKg ?: return@let null
                weightString(R.string.plan_projection, kg1(target, formats), unbroken(formats.dayMonth(date)))
            }
        Text(
            listOfNotNull(goal, projection).joinToString(" · "),
            style = type.small,
            color = colors.ink,
            modifier = Modifier.padding(top = 8.dp),
        )
        PlanWarnings(state)
    }
}

@Composable
internal fun PlanWarnings(state: PlanUiState) {
    val formats = rememberFormats()
    state.warnings.forEach { warning ->
        val text =
            when (warning) {
                PlanWarning.GOAL_BMI_LOW -> stringResource(R.string.plan_warning_bmi)
                PlanWarning.FAST_GAIN -> stringResource(R.string.plan_warning_fast_gain)
                PlanWarning.AT_FLOOR -> stringResource(R.string.plan_warning_floor, formats.integer(state.floorKcal))
                PlanWarning.PROFILE_INCOMPLETE -> if (state.isGuided) stringResource(R.string.plan_warning_profile) else null
            }
        text?.let { Hint(it, Modifier.padding(top = 6.dp), warning = true) }
    }
}

@Composable
internal fun dayKindLabel(kind: DayKind): String =
    stringResource(if (kind == DayKind.TRAINING) R.string.day_kind_training else R.string.day_kind_rest)

/** Direction, pace and target weight. */
@Composable
internal fun GoalFields(
    goal: PlanGoal,
    weightKg: Double?,
    onChange: (PlanGoal) -> Unit,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    val formats = rememberFormats()
    val directions = GoalDirection.entries
    SegmentedSwitch(
        segments = directions.map { Segment(directionLabel(it)) }.toImmutableList(),
        selectedIndex = directions.indexOf(goal.direction),
        onSelect = { onChange(goal.copy(direction = directions[it])) },
        showCheck = false,
        modifier = Modifier.testTag("plan_direction"),
    )
    if (goal.direction == GoalDirection.MAINTAIN) return@Column
    FieldLabel(stringResource(R.string.plan_rate))
    OptionPills(
        options = PlanGoal.RATE_PRESETS_PCT.toImmutableList(),
        selected = goal.weeklyRatePct,
        label = { stringResource(R.string.plan_rate_value, formats.decimal2(it)) },
        onSelect = { onChange(goal.copy(weeklyRatePct = it)) },
        tagPrefix = "plan_rate",
    )
    weightKg?.let { weight ->
        val perWeek = weight * goal.weeklyRatePct / PERCENT
        Hint(weightString(R.string.plan_rate_kg, kg(perWeek, formats)), Modifier.padding(top = 6.dp))
    }
    Column {
        FieldLabel(stringResource(R.string.plan_target_weight))
        CommitNumberField(
            value = goal.targetWeightKg,
            format = { kg1(it, formats) },
            parse = { parseKg(it, formats.units.weight) },
            onCommit = { onChange(goal.copy(targetWeightKg = it)) },
            label = stringResource(R.string.plan_target_weight),
            decimal = true,
            allowEmpty = true,
            suffix = formats.units.weight.symbol,
            modifier = Modifier.testTag("plan_target_weight"),
        )
    }
}

private const val PERCENT = 100.0

/** Sex, year of birth, height and activity: what the starting estimate needs. */
@Composable
internal fun ProfileFields(
    profile: BodyProfile,
    today: LocalDate,
    onChange: (BodyProfile) -> Unit,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    FieldLabel(stringResource(R.string.plan_sex))
    Column(Modifier.selectableGroup()) {
        Sex.entries.forEachIndexed { index, sex ->
            DescribedChoice(sexLabel(sex), null, profile.sex == sex, index > 0, "plan_sex_${sex.name.lowercase()}") {
                onChange(profile.copy(sex = sex))
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        IntField(
            label = stringResource(R.string.plan_birth_year),
            value = profile.birthYear,
            range = OLDEST_BIRTH_YEAR..(today.year - MIN_AGE),
            onCommit = { onChange(profile.copy(birthYear = it)) },
            allowEmpty = true,
            modifier = Modifier.weight(1f).testTag("plan_birth_year"),
        )
        if (rememberFormats().units.height == Stature.CM) {
            HeightInput(profile.heightCm, { onChange(profile.copy(heightCm = it)) }, Modifier.weight(1f))
        }
    }
    if (rememberFormats().units.height == Stature.FEET_INCHES) {
        HeightInput(profile.heightCm, { onChange(profile.copy(heightCm = it)) })
    }
    FieldLabel(stringResource(R.string.plan_activity))
    Column(Modifier.selectableGroup()) {
        ActivityLevel.entries.forEachIndexed { index, level ->
            val (label, body) = activityLabel(level)
            DescribedChoice(label, body, profile.activity == level, index > 0, "plan_activity_${level.name.lowercase()}") {
                onChange(profile.copy(activity = level))
            }
        }
    }
    OptionalBodyFields(profile, onChange)
}

/** Optional training experience (calibrates lean bulk) and estimated body fat % (refines FFM & EA). */
@Composable
internal fun OptionalBodyFields(
    profile: BodyProfile,
    onChange: (BodyProfile) -> Unit,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    val formats = rememberFormats()
    FieldLabel(stringResource(R.string.plan_experience_optional))
    OptionPills(
        options = TrainingExperience.entries.toImmutableList(),
        selected = profile.experience,
        label = { experienceLabel(it) },
        onSelect = { exp ->
            val next = if (profile.experience == exp) null else exp
            onChange(profile.copy(experience = next))
        },
        tagPrefix = "plan_experience",
    )
    FieldLabel(stringResource(R.string.plan_body_fat_optional))
    CommitNumberField(
        value = profile.bodyFatPct,
        format = { formats.decimal(it) },
        parse = { text -> text.replace(',', '.').toDoubleOrNull()?.takeIf { it in BodyFatRange } },
        onCommit = { onChange(profile.copy(bodyFatPct = it)) },
        label = stringResource(R.string.plan_body_fat_optional),
        decimal = true,
        allowEmpty = true,
        suffix = "%",
        modifier = Modifier.testTag("plan_body_fat"),
    )
    Hint(stringResource(R.string.plan_body_fat_hint), Modifier.padding(top = 6.dp))
}

/** A single-choice row with an optional line under the label, a check when chosen. */
@Composable
internal fun DescribedChoice(
    label: String,
    body: String?,
    selected: Boolean,
    showDivider: Boolean,
    tag: String,
    onSelect: () -> Unit,
) {
    val colors = KatekiTheme.colors
    Column {
        if (showDivider) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .semantics { this.selected = selected }
                .pressScale(role = Role.RadioButton, onClick = onSelect)
                .padding(vertical = 8.dp)
                .testTag(tag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = KatekiTheme.type.body, color = colors.ink)
                body?.let { Text(it, style = KatekiTheme.type.small, color = colors.inkSecondary) }
            }
            if (selected) Icon(InkIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
        }
    }
}

/** The three ways to share what protein leaves. */
@Composable
internal fun StyleSwitch(
    style: dev.antomanc.kateki.core.model.MacroStyle,
    onSelect: (dev.antomanc.kateki.core.model.MacroStyle) -> Unit,
) {
    val styles = dev.antomanc.kateki.core.model.MacroStyle.entries
    SegmentedSwitch(
        segments = styles.map { Segment(styleLabel(it)) }.toImmutableList(),
        selectedIndex = styles.indexOf(style),
        onSelect = { onSelect(styles[it]) },
        showCheck = false,
        modifier = Modifier.testTag("plan_style"),
    )
}

/** Guided or manual. */
@Composable
internal fun ModeSwitch(
    guided: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    SegmentedSwitch(
        segments = persistentListOf(Segment(stringResource(R.string.plan_mode_guided)), Segment(stringResource(R.string.plan_mode_manual))),
        selectedIndex = if (guided) 0 else 1,
        onSelect = { onSelect(it == 0) },
        showCheck = false,
        modifier = Modifier.testTag("plan_mode"),
    )
}
