package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.CheckInStatus
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import dev.antomanc.kateki.ui.shared.pigmentMacroLetters
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlin.math.abs

/**
 * This week's check-in, flat on the page under a hairline like any other entry: the proposed day
 * (kcal, change, macros), what it rests on, and the two answers. When nothing changes it only asks
 * for an OK.
 */
@Composable
fun CheckInCard(
    state: PlanUiState,
    actions: PlanActions,
    modifier: Modifier = Modifier,
) {
    val due = state.checkIn as? CheckInStatus.Due ?: return
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val proposal = due.proposal
    val targets = proposal.targets
    val unchanged = proposal.deltaKcal == 0 && !due.goalReached
    Column(modifier.fillMaxWidth().testTag("check_in_card")) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        Text(
            stringResource(R.string.checkin_title),
            style = type.sectionItalic,
            color = colors.ink,
            modifier = Modifier.padding(top = 14.dp).semantics { heading() },
        )
        when {
            due.goalReached -> {
                val target = state.settings.goal.targetWeightKg ?: state.weightKg ?: 0.0
                CheckInSentence(weightString(R.string.checkin_goal_reached, kg1(target, formats), formats.integer(targets.kcal)))
            }

            unchanged -> {
                CheckInSentence(stringResource(R.string.checkin_on_track, formats.integer(targets.kcal)))
            }

            else -> {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
                    Text(formats.integer(targets.kcal), style = type.title, color = colors.ink, modifier = Modifier.alignByBaseline())
                    Text(
                        " " + stringResource(R.string.kcal_unit),
                        style = type.small,
                        color = colors.inkSecondary,
                        modifier = Modifier.alignByBaseline(),
                    )
                    val sign = if (proposal.deltaKcal > 0) "+" else "−"
                    Text(
                        sign + formats.integer(abs(proposal.deltaKcal)),
                        style = type.label,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(start = 10.dp).alignByBaseline(),
                    )
                }
                Text(
                    pigmentMacroLetters(stringResource(R.string.plan_macros, targets.protein, targets.carbs, targets.fat)),
                    style = type.macro,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        state.weightKg?.let { weight ->
            Text(
                weightString(R.string.checkin_basis, kg1(weight, formats), formats.integer(proposal.estimatedTdee)),
                style = type.label,
                color = colors.inkSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Row(Modifier.padding(top = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (unchanged) {
                CardButton(stringResource(R.string.checkin_ok), primary = true, tag = "check_in_ok", onClick = actions::onKeepCheckIn)
            } else {
                CardButton(
                    stringResource(R.string.checkin_apply),
                    primary = true,
                    tag = "check_in_apply",
                    onClick = actions::onApplyCheckIn,
                )
                CardButton(
                    stringResource(R.string.checkin_keep),
                    primary = false,
                    tag = "check_in_keep",
                    onClick = actions::onKeepCheckIn,
                )
            }
        }
    }
}

@Composable
private fun CheckInSentence(text: String) {
    Text(text, style = KatekiTheme.type.small, color = KatekiTheme.colors.ink, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun CardButton(
    label: String,
    primary: Boolean,
    tag: String,
    onClick: () -> Unit,
) = InkButton(
    label = label,
    onClick = onClick,
    modifier = Modifier.testTag(tag),
    kind = if (primary) InkButtonKind.PRIMARY else InkButtonKind.SECONDARY,
)

/**
 * The plan in three lines at the top of Trend: today's kcal and kind of day, the goal, and when
 * the next check-in is. Tapping it opens the plan sheet.
 */
@Composable
fun PlanSummaryRow(
    state: PlanUiState,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val openLabel = stringResource(R.string.plan_open)
    Row(
        modifier
            .fillMaxWidth()
            .pressScale(onClickLabel = openLabel, onClick = onOpen)
            .padding(vertical = 6.dp)
            .testTag("plan_summary"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.plan_title), style = type.label, color = colors.inkSecondary)
            val kcal = formats.integer(state.todayTargets.targets.kcal)
            val first =
                listOfNotNull(
                    stringResource(R.string.plan_today_kcal, kcal),
                    state.todayTargets.kind?.let { dayKindLabel(it).lowercase() },
                ).joinToString(" · ")
            Text(first, style = type.title, color = colors.ink, modifier = Modifier.padding(top = 2.dp))
            val projection =
                state.projectedDate?.let { date ->
                    state.settings.goal.targetWeightKg?.let {
                        weightString(
                            R.string.plan_projection,
                            kg1(it, formats),
                            unbroken(formats.dayMonth(date)),
                        )
                    }
                }
            Text(
                listOfNotNull(goalLine(state.settings.goal, state.weeklyRateKg, formats), projection).joinToString(" · "),
                style = type.small,
                color = colors.ink,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (state.checkIn !is CheckInStatus.Due) {
                Text(
                    checkInLine(state.checkIn, formats, state.today),
                    style = type.small,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
    }
}
