package dev.antomanc.kateki.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

private const val STEP_SLIDE_MILLIS = 420
private const val STEP_SLIDE_SHARE = 4
private val TwoColumnMinWidth = 600.dp
private const val CONTROLS_SHARE = 0.45f
private const val PREVIEW_SHARE = 0.55f

/** The way back from a step after the first: its icon's TalkBack label and what it does. */
class StepBack(
    val label: String,
    val onBack: () -> Unit,
)

/**
 * The scaffold of a multi-step ritual inside an `InkSheet` (Phase Setup, Weekly Check-in): an
 * italic title, a mono `2 / 3` on the right, a back chevron from step 2 on, and [content] for
 * [step] (1-based). Moving forward slides the new step in from the right, moving back from the
 * left, on the ink ease; under [LocalReducedMotion] the step simply swaps.
 */
@Composable
fun StepSheet(
    title: String,
    step: Int,
    stepCount: Int,
    modifier: Modifier = Modifier,
    back: StepBack? = null,
    content: @Composable (step: Int) -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val reduced = LocalReducedMotion.current
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (back != null && step > 1) {
                Box(
                    Modifier.size(48.dp).pressScale(onClickLabel = back.label, onClick = back.onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(InkIcons.ChevronLeft, contentDescription = back.label, tint = colors.inkSecondary, modifier = Modifier.size(20.dp))
                }
            }
            Text(
                title,
                style = type.titleItalic,
                color = colors.ink,
                maxLines = 1,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Text("$step / $stepCount", style = type.label, color = colors.inkSecondary)
        }
        AnimatedContent(
            targetState = step,
            transitionSpec = { stepTransition(reduced) },
            label = "step",
        ) { shown ->
            content(shown)
        }
    }
}

private fun AnimatedContentTransitionScope<Int>.stepTransition(reduced: Boolean): ContentTransform {
    if (reduced) return (EnterTransition.None togetherWith ExitTransition.None).using(SizeTransform(clip = false) { _, _ -> tween(0) })
    val direction = if (targetState > initialState) 1 else -1
    val spec = tween<IntOffset>(STEP_SLIDE_MILLIS, easing = Motion.InkEase)
    val enter =
        slideInHorizontally(spec) { width -> direction * width / STEP_SLIDE_SHARE } +
            fadeIn(tween(STEP_SLIDE_MILLIS, easing = Motion.InkEase))
    val exit =
        slideOutHorizontally(spec) { width -> -direction * width / STEP_SLIDE_SHARE } +
            fadeOut(tween(STEP_SLIDE_MILLIS / 2, easing = Motion.InkEase))
    return (enter togetherWith exit).using(SizeTransform(clip = false) { _, _ -> Motion.settle() })
}

/**
 * A step's controls beside its live preview, split 45/55 by a vertical hairline from 600 dp of
 * available width (the 720 dp inner display). Narrower, the preview sits above the controls, so
 * the curve stays in view while the thumb works the ruler below it.
 */
@Composable
fun TwoColumnStepLayout(
    controls: @Composable () -> Unit,
    preview: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val controlsContent = remember(controls) { movableContentOf { controls() } }
    val previewContent = remember(preview) { movableContentOf { preview() } }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= TwoColumnMinWidth) {
            Row(
                Modifier.fillMaxWidth().drawBehind {
                    val x = size.width * CONTROLS_SHARE
                    drawLine(colors.hairline, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                },
            ) {
                Box(Modifier.weight(CONTROLS_SHARE).padding(end = 20.dp)) { controlsContent() }
                Box(Modifier.weight(PREVIEW_SHARE).padding(start = 20.dp)) { previewContent() }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                previewContent()
                Spacer(Modifier.height(14.dp))
                controlsContent()
            }
        }
    }
}
