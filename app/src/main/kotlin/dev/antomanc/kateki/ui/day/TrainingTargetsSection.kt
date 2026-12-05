package dev.antomanc.kateki.ui.day

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrainingTargets
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableSet

private val WeekdayRes =
    listOf(
        R.string.weekday_mon,
        R.string.weekday_tue,
        R.string.weekday_wed,
        R.string.weekday_thu,
        R.string.weekday_fri,
        R.string.weekday_sat,
        R.string.weekday_sun,
    )

/**
 * Opt-in Training vs Rest day cycling inside Settings -> Targets (Issue #7).
 * When off, only the quiet segmented switch is shown; when on, exposes the weekly default schedule
 * and the training-day macro profile.
 */
@Composable
internal fun TrainingTargetsSection(
    trainingTargets: TrainingTargets,
    onChange: (TrainingTargets) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column(modifier.padding(top = 16.dp)) {
        Text(
            stringResource(R.string.settings_training_cycling),
            style = type.label,
            color = colors.inkSecondary,
        )
        Text(
            stringResource(R.string.settings_training_body),
            style = type.small,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        SegmentedSwitch(
            segments =
                persistentListOf(
                    Segment(stringResource(R.string.settings_training_fixed)),
                    Segment(stringResource(R.string.settings_training_split)),
                ),
            selectedIndex = if (trainingTargets.enabled) 1 else 0,
            onSelect = { onChange(trainingTargets.copy(enabled = it == 1)) },
            showCheck = false,
            modifier = Modifier.padding(top = 10.dp),
        )
        if (!trainingTargets.enabled) return@Column

        Text(
            stringResource(R.string.settings_training_days),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
        )
        WeekdaySelector(
            selectedDays = trainingTargets.trainingDays.toImmutableSet(),
            onToggle = { day ->
                val next =
                    if (day in trainingTargets.trainingDays) {
                        trainingTargets.trainingDays - day
                    } else {
                        trainingTargets.trainingDays + day
                    }
                onChange(trainingTargets.copy(trainingDays = next))
            },
        )
        Text(
            stringResource(R.string.settings_training_targets_label),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
        )
        TargetFields(
            targets = trainingTargets.training,
            onChange = { next: Targets -> onChange(trainingTargets.copy(training = next)) },
        )
    }
}

@Composable
private fun WeekdaySelector(
    selectedDays: ImmutableSet<Int>,
    onToggle: (Int) -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WeekdayRes.forEachIndexed { index, resId ->
            val isoDay = index + 1
            val active = isoDay in selectedDays
            val label = stringResource(resId)
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(CircleShape)
                    .background(if (active) colors.ink else colors.field)
                    .border(1.dp, if (active) colors.ink else colors.rule, CircleShape)
                    .semantics { selected = active }
                    .pressScale(role = Role.Checkbox, onClickLabel = label) { onToggle(isoDay) }
                    .testTag("training_day_$isoDay"),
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
