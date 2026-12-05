package dev.antomanc.kateki.ui.day

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.GoalMode
import dev.antomanc.kateki.core.model.WeightGoal
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import java.util.Locale
import kotlin.math.abs

private val CutRates = persistentListOf(-0.25, -0.4, -0.6)
private val BulkRates = persistentListOf(0.15, 0.25, 0.4)
private val ProteinRates = persistentListOf(1.6, 1.8, 2.0, 2.2)
private const val DOUBLE_EPSILON = 0.01

/**
 * The weight goal in Settings. Without one, Andamento still shows the trend and the TDEE; with
 * one, it also proposes new targets each week (never applied without a tap).
 */
@Composable
internal fun GoalSection(
    goal: WeightGoal,
    onChange: (WeightGoal) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier) {
        SectionTitle(stringResource(R.string.settings_goal))
        Text(stringResource(R.string.settings_goal_body), style = type.small, color = colors.inkSecondary)
        SegmentedSwitch(
            segments =
                persistentListOf(
                    Segment(stringResource(R.string.goal_none)),
                    Segment(stringResource(R.string.goal_cut)),
                    Segment(stringResource(R.string.goal_maintain)),
                    Segment(stringResource(R.string.goal_bulk)),
                ),
            selectedIndex = goal.mode?.let { it.ordinal + 1 } ?: 0,
            onSelect = { index ->
                val mode = GoalMode.entries.getOrNull(index - 1)
                val defaultRate =
                    when (mode) {
                        GoalMode.CUT -> WeightGoal.DEFAULT_CUT_RATE_KG
                        GoalMode.BULK -> WeightGoal.DEFAULT_BULK_RATE_KG
                        GoalMode.MAINTAIN, null -> 0.0
                    }
                onChange(goal.copy(mode = mode, weeklyRateKg = defaultRate))
            },
            showCheck = false,
            modifier = Modifier.padding(top = 12.dp),
        )
        val mode = goal.mode ?: return@Column

        if (mode != GoalMode.MAINTAIN) {
            val options = if (mode == GoalMode.CUT) CutRates else BulkRates
            Text(
                stringResource(R.string.settings_goal_rate),
                style = type.label,
                color = colors.inkSecondary,
                modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
            )
            DoublePillRow(
                options = options,
                selected = goal.weeklyRateKg,
                format = { rate ->
                    val sign = if (rate > 0) "+" else "−"
                    "$sign${String.format(Locale.getDefault(), "%.2f", abs(rate))} kg"
                },
                onSelect = { onChange(goal.copy(weeklyRateKg = it)) },
                tagPrefix = "goal_rate",
            )
        }

        Text(
            stringResource(R.string.settings_goal_protein),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
        )
        DoublePillRow(
            options = ProteinRates,
            selected = goal.proteinPerKg,
            format = { String.format(Locale.getDefault(), "%.1f g/kg", it) },
            onSelect = { onChange(goal.copy(proteinPerKg = it)) },
            tagPrefix = "goal_protein",
        )
    }
}

@Composable
private fun DoublePillRow(
    options: ImmutableList<Double>,
    selected: Double,
    format: (Double) -> String,
    onSelect: (Double) -> Unit,
    tagPrefix: String,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { idx, option ->
            val active = abs(selected - option) < DOUBLE_EPSILON
            val label = format(option)
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(if (active) colors.ink else colors.field)
                    .border(1.dp, if (active) colors.ink else colors.rule, CircleShape)
                    .semantics { this.selected = active }
                    .pressScale(role = Role.RadioButton, onClickLabel = label) { onSelect(option) }
                    .testTag("${tagPrefix}_$idx"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = type.label,
                    color = if (active) colors.canvas else colors.inkSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}
