package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.DaySummary
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.InkSheet
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import java.time.LocalDate
import java.time.LocalTime

private val IdeasGutter = 22.dp

/** Active layer inside Meal Ideas (`Rapido` / `Componi`). */
internal sealed interface MealIdeasLayer {
    val key: String

    data class CloserLayer(
        val closer: DayOverlay.MacroCloser,
    ) : MealIdeasLayer {
        override val key: String get() = "closer"
    }

    data class PlannerLayer(
        val planner: DayOverlay.MealPlanner,
    ) : MealIdeasLayer {
        override val key: String get() = "planner"
    }
}

/**
 * Renders `Rapido` (MacroCloser) or `Componi` (MealPlanner). When launched from inside Quick-Add
 * ([quickAddSession] != null), uses the shared Quick-Add top bar (`‹ Rapido` / `‹ Componi` + time),
 * live remaining-budget strip, and overlaid staging Plate bar with zero nested segmented switch —
 * pressing Back always returns to Quick-Add preserving the plate and time.
 */
@Composable
internal fun MealIdeasSheetContent(
    summary: DaySummary,
    layer: MealIdeasLayer,
    isSaved: Boolean,
    listening: Boolean,
    actions: DayActions,
    onOpenSettings: () -> Unit,
    isToday: Boolean,
    modifier: Modifier = Modifier,
    quickAddSession: DayOverlay.QuickAdd? = null,
    date: LocalDate? = null,
    today: LocalDate? = null,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val dismiss = stringResource(R.string.sheet_close)
    val isCompose = layer is MealIdeasLayer.PlannerLayer
    val isPlanning = (layer as? MealIdeasLayer.PlannerLayer)?.planner?.isPlanning == true
    val still = LocalReducedMotion.current
    var timePickerOpen by remember { mutableStateOf(false) }
    var plateReviewOpen by remember { mutableStateOf(false) }

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (quickAddSession != null) {
                val dayLabel =
                    when {
                        date == null || today == null || date == today -> stringResource(R.string.day_today)
                        date == today.plusDays(1) -> stringResource(R.string.day_tomorrow)
                        else -> formats.dayMonth(date)
                    }
                val plateTotals =
                    remember(quickAddSession.plate) {
                        quickAddSession.plate.plateTotals()
                    }
                QuickAddTopBar(
                    title = stringResource(if (isCompose) R.string.ideas_tab_compose else R.string.ideas_tab_quick),
                    dayLabel = dayLabel,
                    targetTime = quickAddSession.targetTime,
                    onBack = actions::onDismissSheet,
                    onOpenTime = { timePickerOpen = true },
                )
                QuickAddTelemetryStrip(
                    summary = summary,
                    plateTotals = plateTotals,
                )
            } else {
                Row(
                    Modifier.padding(start = IdeasGutter, end = 12.dp, top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(if (isCompose) R.string.ideas_tab_compose else R.string.ideas_tab_quick),
                        style = type.titleItalic,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .pressScale(onClickLabel = dismiss, onClick = actions::onDismissSheet)
                            .semantics { contentDescription = dismiss },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(InkIcons.Close, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(20.dp))
                    }
                }
                val alternate = if (isCompose) R.string.ideas_tab_quick else R.string.ideas_tab_compose
                Row(
                    Modifier
                        .padding(horizontal = IdeasGutter)
                        .testTag("ideas_mode_switch")
                        .pressScale(enabled = !isPlanning) {
                            if (isCompose) actions.onOpenMacroCloser() else actions.planner.onOpenMealPlanner()
                        }.padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val tint = if (isPlanning) colors.inkSecondary else colors.accent
                    Icon(if (isCompose) InkIcons.Trend else InkIcons.Sparkles, null, Modifier.size(18.dp), tint = tint)
                    Text(stringResource(alternate), style = type.smallMedium, color = tint, modifier = Modifier.padding(horizontal = 8.dp))
                    Icon(InkIcons.ChevronRight, null, Modifier.size(14.dp), tint = tint)
                }
            }

            AnimatedContent(
                targetState = layer,
                transitionSpec = {
                    if (still) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(Motion.settle()) togetherWith fadeOut(Motion.settle())
                    }
                },
                contentKey = { it.key },
                label = "meal_ideas_layer",
                modifier = Modifier.weight(1f).padding(bottom = if (quickAddSession?.plate?.isNotEmpty() == true) 80.dp else 0.dp),
            ) { target ->
                when (target) {
                    is MealIdeasLayer.CloserLayer -> {
                        MacroCloserSheetContent(summary, target.closer, actions)
                    }

                    is MealIdeasLayer.PlannerLayer -> {
                        MealPlannerSheetContent(
                            summary = summary,
                            planner = target.planner,
                            isSaved = isSaved,
                            listening = listening,
                            actions = actions,
                            onOpenSettings = onOpenSettings,
                            isToday = isToday,
                            toPlate = quickAddSession != null,
                        )
                    }
                }
            }
        }

        if (quickAddSession != null) {
            AnimatedVisibility(
                visible = quickAddSession.plate.isNotEmpty(),
                enter = if (still) EnterTransition.None else fadeIn(Motion.settle()),
                exit = if (still) ExitTransition.None else fadeOut(Motion.settle()),
                modifier = Modifier.align(Alignment.BottomCenter).imePadding().navigationBarsPadding(),
            ) {
                PlateStagingBar(
                    entries = quickAddSession.plate,
                    onReview = { plateReviewOpen = true },
                    onCommit = actions.timeline::onQuickAddCommitPlate,
                )
            }

            InkSheet(
                visible = timePickerOpen,
                onDismiss = { timePickerOpen = false },
                dismissLabel = dismiss,
            ) {
                QuickHourPickerSheetContent(
                    title = stringResource(R.string.quick_add_time_title),
                    selectedHour = quickAddSession.targetTime.hour,
                    onSelectHour = { hour ->
                        actions.timeline.onQuickAddTimeChange(LocalTime.of(hour, 0))
                        timePickerOpen = false
                    },
                    onClose = { timePickerOpen = false },
                )
            }

            InkSheet(
                visible = plateReviewOpen && quickAddSession.plate.isNotEmpty(),
                onDismiss = { plateReviewOpen = false },
                dismissLabel = dismiss,
            ) {
                PlateReviewSheetContent(
                    entries = quickAddSession.plate,
                    timeline = actions.timeline,
                    onGrams = actions.timeline::onPlateGrams,
                    onRemove = { id ->
                        actions.timeline.onQuickAddRemoveStaged(id)
                        if (quickAddSession.plate.size <= 1) plateReviewOpen = false
                    },
                    onClear = {
                        actions.timeline.onQuickAddClearPlate()
                        plateReviewOpen = false
                    },
                    onCommit = {
                        plateReviewOpen = false
                        actions.timeline.onQuickAddCommitPlate()
                    },
                    onClose = { plateReviewOpen = false },
                )
            }
        }
    }
}
