package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealSitting
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkButtonKind
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/** A change of meal always means a fresh bowl, even for meals grouped into a sitting. */
internal data class ScaleStep(val meal: Meal, val item: MealItem, val first: Boolean)

internal fun List<MealSitting>.scaleSteps(): ImmutableList<ScaleStep> =
    flatMap { it.readyMeals }
        .flatMap { meal -> meal.items.mapIndexed { index, item -> ScaleStep(meal, item, first = index == 0) } }
        .toImmutableList()

internal fun List<ScaleStep>.scaleGrams(index: Int, tare: Int): Double {
    var grams = 0.0
    for (i in index downTo tare) {
        grams += this[i].item.grams
        if (this[i].first) break
    }
    return grams
}

/** Read-only cooking mode. Tare refers to the current ingredient, before it goes into the bowl. */
@Composable
internal fun ScaleWalkthrough(
    steps: ImmutableList<ScaleStep>,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var index by rememberSaveable(steps) { mutableIntStateOf(0) }
    var tare by rememberSaveable(steps) { mutableIntStateOf(0) }
    val step = steps.getOrNull(index) ?: return
    val reduced = LocalReducedMotion.current
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val progress = (index + 1f) / steps.size
    val fraction = if (reduced) progress else animateFloatAsState(progress, Motion.settle(), label = "mise en place").value
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("scale_session")) {
        Canvas(Modifier.fillMaxWidth().height(2.dp)) {
            drawRect(colors.track)
            drawRect(colors.ink, size = Size(size.width * fraction, size.height))
        }
        Text(
            "${index + 1}/${steps.size}   ${formats.time(step.meal.time)} · ${step.meal.title}",
            style = type.label,
            color = colors.inkSecondary,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        if (reduced) {
            ScaleIngredient(step.item)
        } else {
            AnimatedContent(
                index,
                transitionSpec = {
                    val direction = if (targetState > initialState) 1 else -1
                    val enter = slideInHorizontally(Motion.ease(240)) { direction * it / 6 } + fadeIn(Motion.ease(200))
                    val exit = slideOutHorizontally(Motion.ease(180)) { -direction * it / 6 } + fadeOut(Motion.ease(140))
                    enter togetherWith exit
                },
                label = "ingredient",
            ) { position -> ScaleIngredient(steps[position].item) }
        }
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(if (step.first || index == tare) R.string.prep_reset else R.string.prep_on_scale),
                    style = type.small,
                    color = colors.inkSecondary,
                )
                Text(
                    "${formats.decimal(steps.scaleGrams(index, tare))} g",
                    style = type.headline,
                    color = colors.ink,
                    modifier = Modifier.testTag("scale_target"),
                )
            }
            if (!step.first && index > tare) {
                InkButton(stringResource(R.string.prep_tare), { tare = index }, Modifier.testTag("scale_tare"), InkButtonKind.TEXT)
            }
        }
        val last = index == steps.lastIndex
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        ) {
            if (index > 0) {
                InkButton(
                    stringResource(R.string.prep_back),
                    {
                        if (step.first || index == tare) tare = index - 1
                        index--
                    },
                    Modifier.testTag("scale_back"),
                    InkButtonKind.TEXT,
                )
            }
            InkButton(
                stringResource(if (last) R.string.prep_finish else R.string.prep_next),
                { if (last) onFinish() else index++ },
                Modifier.testTag("scale_next"),
            )
        }
    }
}

@Composable
private fun ScaleIngredient(item: MealItem) {
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    val state =
        when (item.weightState) {
            WeightState.RAW -> " · " + stringResource(R.string.state_raw)
            WeightState.COOKED -> " · " + stringResource(R.string.state_cooked)
            WeightState.AS_SERVED -> ""
        }
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Text(item.name + state, style = type.title, color = colors.ink)
        Text(stringResource(R.string.prep_item, rememberFormats().decimal(item.grams)), style = type.body, color = colors.ink)
    }
}
