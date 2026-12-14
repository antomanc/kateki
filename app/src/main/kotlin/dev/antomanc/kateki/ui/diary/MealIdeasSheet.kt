package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.persistentListOf

private val IdeasGutter = 22.dp

/** Active tab inside the unified "What to eat" sheet (`Cosa mangiare`). */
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
 * Unified "What to eat" sheet (`Cosa mangiare`): one header and a two-segment switch between
 * instant 0-token macro closers (`Rapido`) and the AI meal planner (`Componi`).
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
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val dismiss = stringResource(R.string.sheet_close)
    val isCompose = layer is MealIdeasLayer.PlannerLayer
    val isPlanning = (layer as? MealIdeasLayer.PlannerLayer)?.planner?.isPlanning == true
    val still = LocalReducedMotion.current

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = IdeasGutter, end = 12.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.ideas_title),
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
        SegmentedSwitch(
            segments =
                persistentListOf(
                    Segment(stringResource(R.string.ideas_tab_quick)),
                    Segment(stringResource(R.string.ideas_tab_compose)),
                ),
            selectedIndex = if (isCompose) 1 else 0,
            onSelect = { index ->
                if (index == 0) actions.onOpenMacroCloser() else actions.planner.onOpenMealPlanner()
            },
            showCheck = false,
            enabled = !isPlanning,
            modifier =
                Modifier
                    .padding(start = IdeasGutter, end = IdeasGutter, top = 4.dp, bottom = 6.dp)
                    .testTag("ideas_mode_switch"),
        )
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
            modifier = Modifier.weight(1f, fill = false),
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
                    )
                }
            }
        }
    }
}
