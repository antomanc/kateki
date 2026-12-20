package dev.antomanc.kateki.ui.trend

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.window.core.layout.WindowSizeClass
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DayIntake
import dev.antomanc.kateki.core.model.IntakeReview
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.TdeeConfidence
import dev.antomanc.kateki.core.model.WeeklyIntakeSummary
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.WeightCanvasExpandedHeight
import dev.antomanc.kateki.ui.components.WeightCanvasHeight
import dev.antomanc.kateki.ui.components.WeightRuler
import dev.antomanc.kateki.ui.components.liftInk
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.Formats
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.format.weightString
import dev.antomanc.kateki.ui.plan.BodyWeightValue
import dev.antomanc.kateki.ui.plan.PlanActions
import dev.antomanc.kateki.ui.plan.PlanUiState
import dev.antomanc.kateki.ui.shared.ToastHost
import dev.antomanc.kateki.ui.shared.pigmentMacroLetters
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.toImmutableList
import java.time.LocalDate
import kotlin.math.abs

private val TrendGutter = 22.dp
private val WideGutter = 24.dp
private const val LEFT_PANE_WEIGHT = 0.45f
private const val RIGHT_PANE_WEIGHT = 0.55f
private const val DEFAULT_WEIGHT_KG = 70.0
private const val BAR_MAX_HEIGHT_DP = 36

/** Two readings closer than the ruler's 0,1 kg step are the same reading. */
private const val SAME_READING_KG = 0.05
private const val DASH_PX = 6f

/** The plan the Trend tab shows at its top, and how to open it. */
class TrendPlan(
    val state: PlanUiState,
    val actions: PlanActions,
    val onOpen: () -> Unit,
    val onOpenNutrients: () -> Unit = {},
    val onOpenDay: (LocalDate) -> Unit = {},
)

/**
 * The Andamento tab — Kateki's travel journal. Single column on compact screens; 45/55 two-pane
 * split on unfolded foldables (≥600dp) so the weight & energy charts get the space they deserve.
 */
@Composable
fun TrendScreen(
    state: TrendUiState,
    actions: TrendActions,
    plan: TrendPlan,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val wide =
        currentWindowAdaptiveInfoV2().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    LifecycleResumeEffect(Unit) {
        actions.onShown()
        onPauseOrDispose {}
    }
    Box(modifier.fillMaxSize().background(colors.canvas)) {
        state.snapshot?.let { snapshot ->
            if (wide) {
                WideTrend(state, snapshot, plan, actions)
            } else {
                CompactTrend(state, snapshot, plan, actions)
            }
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
private fun CompactTrend(
    state: TrendUiState,
    snapshot: MetabolicSnapshot,
    plan: TrendPlan,
    actions: TrendActions,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    var draftKg by remember(snapshot.latestRawKg) { mutableDoubleStateOf(snapshot.latestRawKg ?: DEFAULT_WEIGHT_KG) }

    Column(
        Modifier
            .fillMaxSize()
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
        TrendPhaseHero(plan, Modifier.padding(top = 10.dp))

        if (plan.state.phase != null || !plan.state.guardrails.allClear) {
            Hairline()
            TrendGuardrailsSection(plan)
        }

        Hairline()
        WeightHeaderAndRuler(
            snapshot = snapshot,
            todayKg = state.todayWeightKg,
            draftKg = draftKg,
            onDraftChange = { draftKg = it },
            onSave = { actions.onLogWeight(draftKg) },
        )

        Hairline()
        TrendWeightAndEnergySection(state, snapshot, plan.state, canvasHeight = WeightCanvasHeight)

        if (plan.state.checkInLogs.isNotEmpty()) {
            Hairline()
            TrendBiofeedbackSection(plan.state)
        }

        Hairline()
        TdeeBlock(snapshot, plan.state)

        Hairline()
        WeeklySummaryBlock(snapshot.weeklySummary, plan.onOpenDay)
        ReviewDays(snapshot, actions::onReview, plan.onOpenDay)

        state.nutrients?.let { report ->
            Hairline()
            NutrientWeek(report, plan.onOpenNutrients)
        }

        Hairline()
        CoachExport(actions::onCopyForCoach)

        if (plan.state.phaseHistory.isNotEmpty()) {
            Hairline()
            TrendPastPhasesSection(plan.state.phaseHistory)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun WideTrend(
    state: TrendUiState,
    snapshot: MetabolicSnapshot,
    plan: TrendPlan,
    actions: TrendActions,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    var draftKg by remember(snapshot.latestRawKg) { mutableDoubleStateOf(snapshot.latestRawKg ?: DEFAULT_WEIGHT_KG) }

    Row(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(LEFT_PANE_WEIGHT)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = WideGutter)
                .padding(top = 10.dp, bottom = 24.dp),
        ) {
            Text(
                stringResource(R.string.trend_title),
                style = type.titleItalic,
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            TrendPhaseHero(plan, Modifier.padding(top = 10.dp))

            if (plan.state.phase != null || !plan.state.guardrails.allClear) {
                Hairline()
                TrendGuardrailsSection(plan)
            }

            Hairline()
            WeightHeaderAndRuler(
                snapshot = snapshot,
                todayKg = state.todayWeightKg,
                draftKg = draftKg,
                onDraftChange = { draftKg = it },
                onSave = { actions.onLogWeight(draftKg) },
            )

            if (plan.state.checkInLogs.isNotEmpty()) {
                Hairline()
                TrendBiofeedbackSection(plan.state)
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.hairline))
        Column(
            Modifier
                .weight(RIGHT_PANE_WEIGHT)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = WideGutter)
                .padding(top = 14.dp, bottom = 24.dp),
        ) {
            TrendWeightAndEnergySection(state, snapshot, plan.state, canvasHeight = WeightCanvasExpandedHeight)

            Hairline()
            TdeeBlock(snapshot, plan.state)

            Hairline()
            WeeklySummaryBlock(snapshot.weeklySummary, plan.onOpenDay)
            ReviewDays(snapshot, actions::onReview, plan.onOpenDay)

            state.nutrients?.let { report ->
                Hairline()
                NutrientWeek(report, plan.onOpenNutrients)
            }

            Hairline()
            CoachExport(actions::onCopyForCoach)

            if (plan.state.phaseHistory.isNotEmpty()) {
                Hairline()
                TrendPastPhasesSection(plan.state.phaseHistory)
            }
            Spacer(Modifier.height(16.dp))
        }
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
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .pressScale(onClickLabel = label, onClick = onCopy)
            .padding(vertical = 6.dp)
            .testTag("trend_coach_copy"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = type.body, color = colors.ink)
            Text(stringResource(R.string.trend_coach_copy_body), style = type.small, color = colors.inkSecondary)
        }
        Icon(InkIcons.ChevronRight, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(16.dp))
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
): String = (if (delta >= 0.0) "+" else "−") + formats.rate(abs(delta))

@Composable
internal fun WeightHeaderAndRuler(
    snapshot: MetabolicSnapshot,
    todayKg: Double?,
    draftKg: Double,
    onDraftChange: (Double) -> Unit,
    onSave: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val focus = LocalFocusManager.current
    val saveLabel = stringResource(if (todayKg != null) R.string.trend_update_weight else R.string.trend_log_weight)
    val trendLabel =
        snapshot.latestEwmaKg?.let { "${formats.kilograms(it)} ${formats.units.weight.symbol}" } ?: stringResource(R.string.trend_no_weight)
    val saved = todayKg != null && abs(formats.units.weight.display(draftKg - todayKg)) < SAME_READING_KG

    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.trend_ewma_label), style = type.label, color = colors.inkSecondary)
                Text(trendLabel, style = type.title, color = colors.ink)
                snapshot.weeklyWeightDeltaKg?.let {
                    Text(
                        weightString(R.string.trend_weekly_delta, signedKg(it, formats)),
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
                    BodyWeightValue(draftKg, onDraftChange)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        WeightRuler(
            weightKg = draftKg,
            onWeightChange = onDraftChange,
            accessibilityLabel = weightString(R.string.trend_weight_ruler_cd),
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            InkButton(
                label = saveLabel,
                onClick = {
                    focus.clearFocus()
                    onSave()
                },
                modifier = Modifier.testTag("trend_save_weight_button"),
                kind = if (saved) InkButtonKind.SECONDARY else InkButtonKind.PRIMARY,
            )
        }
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
        if (explained) {
            Text(stringResource(R.string.trend_tdee_explain), style = type.small, color = colors.inkSecondary)
            snapshot.expenditureState?.let { state ->
                Text(
                    stringResource(R.string.tdee_detail, state.modelSdKcal.toInt(), state.stepAdjustmentKcal),
                    style = type.small,
                    color = colors.inkSecondary,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val tdee = snapshot.estimatedTdee
        if (tdee == null) {
            val text =
                snapshot.heldTdee?.let { stringResource(R.string.tdee_paused, formats.integer(it)) }
                    ?: plan.profileTdee?.let { stringResource(R.string.plan_expenditure_profile, formats.integer(it)) }
                    ?: stringResource(R.string.plan_expenditure_none)
            Text(text, style = type.small, color = colors.inkSecondary)
            return@Column
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(formats.integer(tdee), style = type.headline, color = colors.ink, modifier = Modifier.alignByBaseline())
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
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(colors.field)
                    .border(1.dp, colors.hairline, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(confidence, style = type.label, color = colors.inkSecondary)
            }
        }
        val series =
            remember(snapshot.expenditureState?.series) {
                snapshot.expenditureState
                    ?.series
                    .orEmpty()
                    .toImmutableList()
            }
        if (series.size >= 2) {
            Spacer(Modifier.height(14.dp))
            ExpenditureChart(series)
        }
        if (plan.inGraceWindow) {
            Text(
                stringResource(R.string.trend_tdee_grace_note),
                style = type.small,
                color = colors.inkSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** The week's averages, how close they came to the plan, and one bar per day against its target. */
@Composable
internal fun WeeklySummaryBlock(summary: WeeklyIntakeSummary, onOpenDay: (LocalDate) -> Unit) {
    var selectedDate by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var metric by rememberSaveable { mutableStateOf(WeekMetric.ENERGY) }
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    Column {
        Text(stringResource(R.string.trend_weekly_section), style = type.sectionItalic, color = colors.ink)
        Spacer(Modifier.height(8.dp))
        if (summary.daysLogged == 0 && summary.dailyBars.none { it.nutrients.kcal > 0 }) {
            Text(stringResource(R.string.trend_weekly_empty), style = type.small, color = colors.inkSecondary)
            return@Column
        }
        Text(stringResource(R.string.week_coverage, summary.daysLogged), style = type.small, color = colors.inkSecondary)
        Spacer(Modifier.height(12.dp))
        WeekMetricPicker(summary, metric, onSelect = { metric = it })
        val macro = metric != WeekMetric.ENERGY
        val legend =
            when {
                summary.daysLogged == 0 -> stringResource(R.string.week_partial)
                macro -> stringResource(metric.nameRes) + " · " + stringResource(R.string.week_avg, formats.integer(metric.mean(summary)))
                else -> stringResource(R.string.trend_adherence, summary.adherencePct)
            }
        Text(legend, style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(vertical = 8.dp))
        val peak = maxOf(summary.dailyBars.maxOfOrNull { maxOf(metric.value(it), metric.guide(it, summary)) } ?: 0, 1)
        val barsLabel = if (macro) legend else stringResource(R.string.trend_bars_cd)
        val pigment = metric.ink()
        val dash = remember { PathEffect.dashPathEffect(floatArrayOf(DASH_PX, DASH_PX)) }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = (BAR_MAX_HEIGHT_DP + 18).dp)
                .semantics { contentDescription = barsLabel },
            verticalAlignment = Alignment.Bottom,
        ) {
            summary.dailyBars.forEach { day ->
                val active = day.date == selectedDate
                val target =
                    when {
                        active -> colors.accent
                        !day.complete -> colors.rule
                        metric.value(day) > 0 -> pigment
                        else -> colors.hairline
                    }
                val still = LocalReducedMotion.current
                val ink by animateColorAsState(target, if (still) snap() else Motion.ease(180), label = "dayBar")
                val breadth by animateFloatAsState(
                    if (active) 12f else 6f,
                    if (still) snap() else Motion.ease(200),
                    label = "selected width",
                )
                val amount = metric.value(day)
                val guide = metric.guide(day, summary)
                val label =
                    if (macro) {
                        "${formats.dayMonth(day.date)} · ${stringResource(metric.nameRes)} ${formats.integer(amount)} g"
                    } else {
                        formats.barLabel(day)
                    }
                val ratio = (amount.toFloat() / peak).coerceIn(0f, 1f)
                val targetRatio = (guide.toFloat() / peak).coerceIn(0f, 1f)
                val height = (ratio * BAR_MAX_HEIGHT_DP).dp.coerceAtLeast(if (amount > 0) 4.dp else 1.dp)
                // All seven bars animate in the draw phase. Labels and touch bounds never remeasure.
                val barHeight by animateDpAsState(height, if (still) snap() else Motion.ease(320), label = "week")
                val guideHeight by animateFloatAsState(targetRatio, if (still) snap() else Motion.ease(320), label = "weekly guide")
                val partial = if (day.complete) "" else " · " + stringResource(R.string.trend_partial)
                Column(
                    Modifier
                        .weight(1f)
                        .pressScale { selectedDate = if (active) null else day.date }
                        .testTag("week_${day.date}")
                        .semantics {
                            contentDescription = label + partial
                            selected = active
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Canvas(Modifier.fillMaxWidth().height(BAR_MAX_HEIGHT_DP.dp)) {
                        val h = barHeight.toPx()
                        val w = breadth.dp.toPx()
                        drawRoundRect(
                            color = ink,
                            topLeft = Offset(center.x - w / 2f, size.height - h),
                            size = Size(w, h),
                            cornerRadius = CornerRadius(1.dp.toPx()),
                        )
                        if (guide > 0) {
                            val y = size.height * (1f - guideHeight)
                            drawLine(
                                color = colors.inkSecondary,
                                start = Offset(4.dp.toPx(), y),
                                end = Offset(size.width - 4.dp.toPx(), y),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = dash,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        day.date.dayOfMonth.toString(),
                        style = type.rulerLabel,
                        color = if (active) colors.accent else colors.inkSecondary,
                    )
                }
            }
        }
        val selection = summary.dailyBars.firstOrNull { it.date == selectedDate }
        val hasPartial = summary.dailyBars.any { !it.complete }
        val slot =
            with(LocalDensity.current) {
                type.label.lineHeight.toDp() * 2 + 16.dp + if (hasPartial) type.small.lineHeight.toDp() else 0.dp
            }
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = maxOf(56.dp, slot))
                .liftInk(selection?.date)
                .semantics { liveRegion = LiveRegionMode.Polite },
            contentAlignment = Alignment.CenterStart,
        ) {
            if (selection == null) {
                Text(stringResource(R.string.week_hint), style = type.small, color = colors.inkSecondary)
            } else {
                DayReading(selection, onOpenDay)
            }
        }
    }
}

private fun Formats.barLabel(day: DayIntake): String =
    "${dayMonth(day.date)} · ${integer(day.nutrients.kcal)} / ${integer(day.targetKcal)} kcal"

@Composable
private fun DayReading(day: DayIntake, onOpenDay: (LocalDate) -> Unit) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val date = formats.dayMonth(day.date)
    val label = stringResource(R.string.trend_open_day, date)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .pressScale(onClickLabel = label) { onOpenDay(day.date) }
            .testTag("week_open")
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                formats.barLabel(day),
                style = type.labelMedium,
                color = colors.ink,
            )
            val n = day.nutrients
            Text(
                pigmentMacroLetters(stringResource(R.string.plan_macros, n.protein, n.carbs, n.fat)),
                style = type.label,
                color = colors.inkSecondary,
            )
            if (!day.complete) Text(stringResource(R.string.trend_partial), style = type.small, color = colors.inkSecondary)
        }
        Text(stringResource(R.string.tab_diary), style = type.small, color = colors.accent)
        Icon(InkIcons.ChevronRight, null, Modifier.size(16.dp), tint = colors.accent)
    }
}

@Composable
internal fun ReviewDays(
    snapshot: MetabolicSnapshot,
    onReview: (LocalDate, IntakeReview?) -> Unit,
    onOpenDay: (LocalDate) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val formats = rememberFormats()
    val days = snapshot.diaryWindow
    val excluded = days.count { !it.complete && it.nutrients.kcal > 0 }
    val title = stringResource(R.string.tdee_review)
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .pressScale(onClickLabel = title) { expanded = !expanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = type.small, color = colors.ink, modifier = Modifier.weight(1f))
            if (excluded > 0) {
                Text(
                    "$excluded ${stringResource(R.string.trend_partial)}",
                    style = type.label,
                    color = colors.inkSecondary,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
            Icon(
                InkIcons.ChevronDown,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(16.dp).rotate(if (expanded) 180f else 0f),
            )
        }
        if (!expanded) return@Column
        Text(stringResource(R.string.tdee_help), style = KatekiTheme.type.small, color = KatekiTheme.colors.inkSecondary)
        days.asReversed().forEach { day ->
            val empty = day.nutrients.kcal == 0
            val status =
                when {
                    day.review != null -> reviewLabel(day.review)
                    empty -> stringResource(R.string.tdee_empty)
                    day.complete -> stringResource(R.string.tdee_auto)
                    else -> stringResource(R.string.trend_partial)
                }
            val active = selected == day.date
            ReviewAction("${formats.dayMonth(day.date)} · ${formats.integer(day.nutrients.kcal)} kcal · $status") {
                selected = if (active) null else day.date
            }
            if (active) {
                Column(Modifier.padding(start = 16.dp)) {
                    val choices =
                        if (empty) {
                            listOf(
                                IntakeReview.FAST,
                            )
                        } else {
                            listOf(IntakeReview.COMPLETE, IntakeReview.INCOMPLETE, IntakeReview.ESTIMATED)
                        }
                    (choices + null).forEach { choice ->
                        ReviewAction(reviewLabel(choice)) {
                            onReview(day.date, choice)
                            selected = null
                        }
                    }
                    ReviewAction(stringResource(R.string.trend_open_day, formats.dayMonth(day.date))) { onOpenDay(day.date) }
                }
            }
        }
    }
}

@Composable
private fun reviewLabel(review: IntakeReview?): String =
    stringResource(
        when (review) {
            IntakeReview.COMPLETE -> R.string.tdee_complete
            IntakeReview.INCOMPLETE -> R.string.tdee_incomplete
            IntakeReview.ESTIMATED -> R.string.tdee_estimated
            IntakeReview.FAST -> R.string.tdee_fast
            null -> R.string.tdee_auto
        },
    )

@Composable
private fun ReviewAction(label: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).pressScale { onClick() }, contentAlignment = Alignment.CenterStart) {
        Text(label, style = KatekiTheme.type.label, color = KatekiTheme.colors.accent)
    }
}
