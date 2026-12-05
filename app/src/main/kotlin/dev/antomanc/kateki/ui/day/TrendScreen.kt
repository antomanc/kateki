package dev.antomanc.kateki.ui.day

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.MetabolicSnapshot
import dev.antomanc.kateki.core.model.TargetProposal
import dev.antomanc.kateki.core.model.TdeeConfidence
import dev.antomanc.kateki.core.model.WeeklyIntakeSummary
import dev.antomanc.kateki.ui.components.InkToast
import dev.antomanc.kateki.ui.components.InkToastContent
import dev.antomanc.kateki.ui.components.WeightRuler
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

private val TrendGutter = 22.dp
private const val DEFAULT_WEIGHT_KG = 70.0
private const val BAR_MAX_HEIGHT_DP = 36
private const val TOAST_MS = 2_400L
private val MaxContentWidth = 640.dp

/**
 * The Andamento tab: morning weigh-in ruler (`0.1 kg`), the EWMA weight chart, the estimated
 * TDEE with the weekly proposal when a goal is set, and the last seven finished days.
 */
@Composable
fun TrendScreen(
    state: TrendUiState,
    actions: TrendActions,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    LifecycleResumeEffect(Unit) {
        actions.onShown()
        onPauseOrDispose {}
    }
    state.toast?.let { toast ->
        LaunchedEffect(toast.id) {
            delay(TOAST_MS)
            actions.onToastTimeout(toast.id)
        }
    }
    Box(modifier.fillMaxSize().background(colors.canvas)) {
        state.snapshot?.let { snapshot ->
            TrendContent(
                snapshot = snapshot,
                targetKcal = state.targets.kcal,
                onLogWeight = actions::onLogWeight,
                onApplyProposal = actions::onApplyTargetProposal,
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = MaxContentWidth),
            )
        }
        InkToast(
            content = state.toast?.let { InkToastContent(key = it.id, message = it.message.text(), actionLabel = null) },
            onAction = {},
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
        )
    }
}

@Composable
private fun TrendContent(
    snapshot: MetabolicSnapshot,
    targetKcal: Int,
    onLogWeight: (Double) -> Unit,
    onApplyProposal: () -> Unit,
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

        WeightHeaderAndRuler(
            snapshot = snapshot,
            draftKg = draftKg,
            onDraftChange = { draftKg = it },
            onSave = { onLogWeight(draftKg) },
        )

        Hairline()
        Text(stringResource(R.string.trend_weight_section), style = type.sectionItalic, color = colors.ink)
        Spacer(Modifier.height(6.dp))
        TrendChart(snapshot.trendPoints.toImmutableList())

        Hairline()
        TdeeBlock(snapshot, onApplyProposal)

        Hairline()
        WeeklySummaryBlock(snapshot.weeklySummary, targetKcal)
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

@Composable
private fun WeightHeaderAndRuler(
    snapshot: MetabolicSnapshot,
    draftKg: Double,
    onDraftChange: (Double) -> Unit,
    onSave: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val locale = Locale.getDefault()
    val saveLabel = stringResource(R.string.trend_log_weight)
    val ewmaLabel =
        snapshot.latestEwmaKg?.let { String.format(locale, "%.1f kg", it) } ?: stringResource(R.string.trend_no_weight)
    val deltaText =
        snapshot.weeklyWeightDeltaKg?.let { delta ->
            val sign = if (delta >= 0.0) "+" else "−"
            stringResource(R.string.trend_weekly_delta, "$sign${String.format(locale, "%.2f", abs(delta))}")
        }

    Column(Modifier.padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.trend_ewma_label), style = type.label, color = colors.inkSecondary)
                Text(ewmaLabel, style = type.title, color = colors.ink)
                deltaText?.let {
                    Text(it, style = type.label, color = colors.inkSecondary)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(stringResource(R.string.trend_today_scale), style = type.label, color = colors.inkSecondary)
                Text(String.format(locale, "%.1f kg", draftKg), style = type.macro, color = colors.accent)
            }
        }
        Spacer(Modifier.height(10.dp))
        WeightRuler(
            weightKg = draftKg,
            onWeightChange = onDraftChange,
            accessibilityLabel = stringResource(R.string.trend_weight_ruler_cd),
        )
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .clip(CircleShape)
                .background(colors.ink)
                .pressScale(onClickLabel = saveLabel, onClick = onSave)
                .padding(horizontal = 18.dp, vertical = 12.dp)
                .testTag("trend_save_weight_button"),
            contentAlignment = Alignment.Center,
        ) {
            Text(saveLabel, style = type.small, color = colors.canvas)
        }
    }
}

@Composable
private fun TdeeBlock(
    snapshot: MetabolicSnapshot,
    onApplyProposal: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    Column {
        Text(stringResource(R.string.trend_tdee_section), style = type.sectionItalic, color = colors.ink)
        Spacer(Modifier.height(8.dp))
        val tdee = snapshot.estimatedTdee
        if (tdee == null) {
            Text(
                stringResource(R.string.trend_tdee_collecting, snapshot.weighInCount, snapshot.validIntakeDays),
                style = type.small,
                color = colors.inkSecondary,
            )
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
            val confLabel =
                stringResource(
                    if (snapshot.confidence == TdeeConfidence.CONFIDENT) {
                        R.string.trend_confidence_high
                    } else {
                        R.string.trend_confidence_low
                    },
                )
            Text(confLabel, style = type.label, color = colors.inkSecondary, modifier = Modifier.alignByBaseline())
        }
        snapshot.proposal?.let { proposal ->
            ProposalBlock(proposal, onApplyProposal)
        }
    }
}

@Composable
private fun ProposalBlock(
    proposal: TargetProposal,
    onApply: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val sign = if (proposal.deltaKcal >= 0) "+" else "−"
    val applyLabel = stringResource(R.string.trend_proposal_apply)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .height(IntrinsicSize.Min),
    ) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(colors.accent))
        Column(Modifier.padding(start = 12.dp)) {
            Text(stringResource(R.string.trend_proposal_title), style = type.label, color = colors.accent)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(
                    R.string.trend_proposal_summary,
                    formats.integer(proposal.targets.kcal),
                    "$sign${formats.integer(abs(proposal.deltaKcal))}",
                    proposal.targets.protein,
                    proposal.targets.carbs,
                    proposal.targets.fat,
                ),
                style = type.small,
                color = colors.ink,
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(colors.accent)
                    .pressScale(onClickLabel = applyLabel, onClick = onApply)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("trend_apply_proposal_button"),
                contentAlignment = Alignment.Center,
            ) {
                Text(applyLabel, style = type.small, color = colors.canvas)
            }
        }
    }
}

@Composable
private fun WeeklySummaryBlock(
    summary: WeeklyIntakeSummary,
    targetKcal: Int,
) {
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
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                "${formats.integer(summary.avgKcal)} ${stringResource(R.string.kcal_unit)}",
                style = type.macro,
                color = colors.ink,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "P ${summary.avgProtein} · C ${summary.avgCarbs} · F ${summary.avgFat}",
                style = type.label,
                color = colors.inkSecondary,
            )
            Spacer(Modifier.weight(1f))
            Text("${summary.adherencePct}%", style = type.label, color = colors.inkSecondary)
        }
        Spacer(Modifier.height(12.dp))
        val maxKcal = maxOf(targetKcal, summary.dailyBars.maxOfOrNull { it.nutrients.kcal } ?: 0, 1)
        Row(
            Modifier.fillMaxWidth().height((BAR_MAX_HEIGHT_DP + 18).dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            summary.dailyBars.forEach { day ->
                val ratio = (day.nutrients.kcal.toFloat() / maxKcal.toFloat()).coerceIn(0f, 1f)
                val barHeight = (ratio * BAR_MAX_HEIGHT_DP).dp.coerceAtLeast(if (day.nutrients.kcal > 0) 4.dp else 1.dp)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .width(14.dp)
                            .height(barHeight)
                            .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                            .background(if (day.nutrients.kcal > 0) colors.ink else colors.hairline),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(day.date.dayOfMonth.toString(), style = type.rulerLabel, color = colors.inkSecondary)
                }
            }
        }
    }
}
