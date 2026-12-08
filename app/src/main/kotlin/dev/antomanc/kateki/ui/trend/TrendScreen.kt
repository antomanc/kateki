package dev.antomanc.kateki.ui.trend

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.TdeeConfidence
import dev.antomanc.kateki.core.model.WeeklyIntakeSummary
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.WeightRuler
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.plan.CheckInCard
import dev.antomanc.kateki.ui.plan.PlanActions
import dev.antomanc.kateki.ui.plan.PlanSummaryRow
import dev.antomanc.kateki.ui.plan.PlanUiState
import dev.antomanc.kateki.ui.shared.ToastHost
import dev.antomanc.kateki.ui.shared.pigmentMacroLetters
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.abs

private val TrendGutter = 22.dp
private const val DEFAULT_WEIGHT_KG = 70.0
private const val BAR_MAX_HEIGHT_DP = 36

/** Two readings closer than the ruler's 0,1 kg step are the same reading. */
private const val SAME_READING_KG = 0.05
private val MaxContentWidth = 640.dp
private const val DASH_PX = 6f

/** The plan the Trend tab shows at its top, and how to open it. */
class TrendPlan(
    val state: PlanUiState,
    val actions: PlanActions,
    val onOpen: () -> Unit,
    val onOpenNutrients: () -> Unit = {},
)

/**
 * The Andamento tab: the plan in three lines (and the check-in when due), the morning weigh-in
 * ruler, the trend weight chart, what you burn, the last seven finished days and their nutrients.
 */
@Composable
fun TrendScreen(
    state: TrendUiState,
    actions: TrendActions,
    plan: TrendPlan,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    LifecycleResumeEffect(Unit) {
        actions.onShown()
        onPauseOrDispose {}
    }
    Box(modifier.fillMaxSize().background(colors.canvas)) {
        state.snapshot?.let { snapshot ->
            TrendContent(
                state = state,
                snapshot = snapshot,
                plan = plan,
                onLogWeight = actions::onLogWeight,
                onCopyForCoach = actions::onCopyForCoach,
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = MaxContentWidth),
            )
        }
        ToastHost(
            toast = state.toast,
            onTimeout = actions::onToastTimeout,
            modifier = Modifier.align(Alignment.BottomCenter),
            bottomPadding = 16.dp,
        )
    }
}

@Composable
private fun TrendContent(
    state: TrendUiState,
    snapshot: MetabolicSnapshot,
    plan: TrendPlan,
    onLogWeight: (Double) -> Unit,
    onCopyForCoach: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    var draftKg by remember(snapshot.latestRawKg) { mutableDoubleStateOf(snapshot.latestRawKg ?: DEFAULT_WEIGHT_KG) }

    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = TrendGutter)
            .padding(top = 10.dp, bottom = 24.dp),
    ) {
        Text(
            stringResource(R.string.trend_title),
            style = type.titleItalic,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        PlanSummaryRow(plan.state, plan.onOpen, Modifier.padding(top = 10.dp))
        CheckInCard(plan.state, plan.actions, Modifier.padding(top = 12.dp))

        Hairline()
        WeightHeaderAndRuler(
            snapshot = snapshot,
            todayKg = state.todayWeightKg,
            draftKg = draftKg,
            onDraftChange = { draftKg = it },
            onSave = { onLogWeight(draftKg) },
        )

        Hairline()
        Text(stringResource(R.string.trend_weight_section), style = type.sectionItalic, color = colors.ink)
        Spacer(Modifier.height(6.dp))
        TrendChart(snapshot.trendPoints.toImmutableList())

        Hairline()
        TdeeBlock(snapshot, plan.state)

        Hairline()
        WeeklySummaryBlock(snapshot.weeklySummary)

        state.nutrients?.let { report ->
            Hairline()
            NutrientWeek(report, plan.onOpenNutrients)
        }

        Hairline()
        CoachExport(onCopyForCoach)
        Spacer(Modifier.height(16.dp))
    }
}

/** Copies the last two weeks for an AI assistant: one tap, no account, nothing leaves until pasted. */
@Composable
private fun CoachExport(
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val label = stringResource(R.string.trend_coach_copy)
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .pressScale(onClickLabel = label, onClick = onCopy)
            .padding(vertical = 6.dp)
            .testTag("trend_coach_copy"),
    ) {
        Text(label, style = type.body, color = colors.ink)
        Text(stringResource(R.string.trend_coach_copy_body), style = type.small, color = colors.inkSecondary)
    }
}

@Composable
private fun Hairline() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp)
            .height(1.dp)
            .background(KatekiTheme.colors.hairline),
    )
}

private fun signedKg(
    delta: Double,
    formats: Formats,
): String = (if (delta >= 0.0) "+" else "−") + formats.decimal2(abs(delta))

@Composable
private fun WeightHeaderAndRuler(
    snapshot: MetabolicSnapshot,
    todayKg: Double?,
    draftKg: Double,
    onDraftChange: (Double) -> Unit,
    onSave: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val saveLabel = stringResource(if (todayKg != null) R.string.trend_update_weight else R.string.trend_log_weight)
    val trendLabel = snapshot.latestEwmaKg?.let { "${formats.kilograms(it)} kg" } ?: stringResource(R.string.trend_no_weight)
    // Today's reading is already saved and the ruler still shows it: nothing to save, a check says so.
    val saved = todayKg != null && abs(draftKg - todayKg) < SAME_READING_KG

    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.trend_ewma_label), style = type.label, color = colors.inkSecondary)
                Text(trendLabel, style = type.title, color = colors.ink)
                snapshot.weeklyWeightDeltaKg?.let {
                    Text(
                        stringResource(R.string.trend_weekly_delta, signedKg(it, formats)),
                        style = type.label,
                        color = colors.inkSecondary,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(stringResource(R.string.trend_today_scale), style = type.label, color = colors.inkSecondary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (saved) {
                        val savedLabel = stringResource(R.string.trend_today_saved_cd)
                        Icon(
                            InkIcons.Check,
                            contentDescription = savedLabel,
                            tint = colors.inkSecondary,
                            modifier = Modifier.padding(end = 4.dp).size(12.dp),
                        )
                    }
                    Text("${formats.kilograms(draftKg)} kg", style = type.macro, color = colors.ink)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        WeightRuler(
            weightKg = draftKg,
            onWeightChange = onDraftChange,
            accessibilityLabel = stringResource(R.string.trend_weight_ruler_cd),
        )
        Spacer(Modifier.height(10.dp))
        InkButton(
            label = saveLabel,
            onClick = onSave,
            modifier = Modifier.testTag("trend_save_weight_button"),
            kind = if (saved) InkButtonKind.SECONDARY else InkButtonKind.PRIMARY,
        )
    }
}

/** What you burn, with a tap-to-read line on where the number comes from. */
@Composable
private fun TdeeBlock(
    snapshot: MetabolicSnapshot,
    plan: PlanUiState,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    var explained by rememberSaveable { mutableStateOf(false) }
    val explainLabel = stringResource(R.string.trend_tdee_explain_cd)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.trend_tdee_section),
                style = type.sectionItalic,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .size(48.dp)
                    .pressScale(onClickLabel = explainLabel) { explained = !explained }
                    .semantics { contentDescription = explainLabel }
                    .testTag("trend_tdee_explain"),
                // The disc ends on the gutter, like "Calibrato" below it; the touch box extends inward.
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    Modifier.size(20.dp).clip(CircleShape).border(1.dp, colors.rule, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("?", style = type.label, color = colors.inkSecondary)
                }
            }
        }
        if (explained) Text(stringResource(R.string.trend_tdee_explain), style = type.small, color = colors.inkSecondary)
        Spacer(Modifier.height(8.dp))
        val tdee = snapshot.estimatedTdee
        if (tdee == null) {
            val text =
                plan.profileTdee?.let { stringResource(R.string.plan_expenditure_profile, formats.integer(it)) }
                    ?: stringResource(R.string.plan_expenditure_none)
            Text(text, style = type.small, color = colors.inkSecondary)
            return@Column
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(formats.integer(tdee), style = type.title, color = colors.ink, modifier = Modifier.alignByBaseline())
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.trend_kcal_per_day),
                style = type.small,
                color = colors.inkSecondary,
                modifier = Modifier.alignByBaseline(),
            )
            Spacer(Modifier.weight(1f))
            val confidence =
                stringResource(
                    if (snapshot.confidence == TdeeConfidence.CONFIDENT) R.string.trend_confidence_high else R.string.trend_confidence_low,
                )
            Text(confidence, style = type.label, color = colors.inkSecondary, modifier = Modifier.alignByBaseline())
        }
    }
}

/** The week's averages, how close they came to the plan, and one bar per day against its target. */
@Composable
private fun WeeklySummaryBlock(summary: WeeklyIntakeSummary) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    Column {
        Text(stringResource(R.string.trend_weekly_section), style = type.sectionItalic, color = colors.ink)
        Spacer(Modifier.height(8.dp))
        if (summary.daysLogged == 0) {
            Text(stringResource(R.string.trend_weekly_empty), style = type.small, color = colors.inkSecondary)
            return@Column
        }
        // The average and how close it came to the plan share a line; the macros take the next one,
        // so the verdict never wraps into them on the cover screen.
        Row(Modifier.fillMaxWidth()) {
            Text(
                "${formats.integer(summary.avgKcal)} ${stringResource(R.string.kcal_unit)}",
                style = type.macro,
                color = colors.ink,
                modifier = Modifier.alignByBaseline(),
            )
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.trend_adherence, summary.adherencePct),
                style = type.label,
                color = colors.inkSecondary,
                modifier = Modifier.padding(start = 12.dp).alignByBaseline(),
            )
        }
        Text(
            pigmentMacroLetters(stringResource(R.string.plan_macros, summary.avgProtein, summary.avgCarbs, summary.avgFat)),
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        val maxKcal = maxOf(summary.dailyBars.maxOfOrNull { maxOf(it.nutrients.kcal, it.targetKcal) } ?: 0, 1)
        val barsLabel = stringResource(R.string.trend_bars_cd)
        Row(
            Modifier
                .fillMaxWidth()
                .height((BAR_MAX_HEIGHT_DP + 18).dp)
                .semantics { contentDescription = barsLabel },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            summary.dailyBars.forEach { day ->
                val ratio = (day.nutrients.kcal.toFloat() / maxKcal.toFloat()).coerceIn(0f, 1f)
                val targetRatio = (day.targetKcal.toFloat() / maxKcal.toFloat()).coerceIn(0f, 1f)
                val barHeight = (ratio * BAR_MAX_HEIGHT_DP).dp.coerceAtLeast(if (day.nutrients.kcal > 0) 4.dp else 1.dp)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(BAR_MAX_HEIGHT_DP.dp), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            Modifier
                                // An ink stroke, not a slab: lighter than the weight curve above it.
                                .width(6.dp)
                                .height(barHeight)
                                .clip(RoundedCornerShape(topStart = 1.dp, topEnd = 1.dp))
                                .background(if (day.nutrients.kcal > 0) colors.ink else colors.hairline),
                        )
                        if (day.targetKcal > 0) {
                            val rule = colors.inkSecondary
                            Canvas(Modifier.fillMaxWidth().height(BAR_MAX_HEIGHT_DP.dp)) {
                                val y = size.height * (1f - targetRatio)
                                drawLine(
                                    color = rule,
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(DASH_PX, DASH_PX)),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(day.date.dayOfMonth.toString(), style = type.rulerLabel, color = colors.inkSecondary)
                }
            }
        }
    }
}
