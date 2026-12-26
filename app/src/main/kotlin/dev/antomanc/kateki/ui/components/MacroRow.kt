package dev.antomanc.kateki.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.core.model.RoundedNutrients
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

/** Food diary labels and spoken descriptions for the three macros, from string resources. */
data class MacroLabels(
    val protein: String,
    val carbs: String,
    val fat: String,
    val describe: (letter: String, eaten: Int, target: Int) -> String,
)

/**
 * Macronutrients in three columns or stacked rows spanning exactly the ink bar's width, each with a 4 dp
 * underline in its earth tone filled to eaten/target.
 */
@Composable
fun MacroRow(
    consumed: RoundedNutrients,
    targets: Targets,
    labels: MacroLabels,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        val stacked =
            maxWidth < with(LocalDensity.current) {
                KatekiTheme.type.macro.fontSize
                    .toDp() * 22
            } + 36.dp
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Macro(labels.protein, consumed.protein, targets.protein, colors.protein, labels, true, Modifier.fillMaxWidth())
                Macro(labels.carbs, consumed.carbs, targets.carbs, colors.carbs, labels, true, Modifier.fillMaxWidth())
                Macro(labels.fat, consumed.fat, targets.fat, colors.fat, labels, true, Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Macro(labels.protein, consumed.protein, targets.protein, colors.protein, labels, false, Modifier.weight(1f))
                Macro(labels.carbs, consumed.carbs, targets.carbs, colors.carbs, labels, false, Modifier.weight(1f))
                Macro(labels.fat, consumed.fat, targets.fat, colors.fat, labels, false, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Macro(
    letter: String,
    eaten: Int,
    target: Int,
    tone: Color,
    labels: MacroLabels,
    stacked: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val fraction by animateFloatAsState(
        if (target > 0) (eaten.toFloat() / target).coerceIn(0f, 1f) else 0f,
        if (LocalReducedMotion.current) snap() else Motion.ease(280),
        label = "macro",
    )
    Column(modifier.clearAndSetSemantics { contentDescription = labels.describe(letter, eaten, target) }) {
        if (stacked) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(letter, style = type.smallMedium, color = tone, modifier = Modifier.weight(1f))
                OdometerNumber(eaten, type.label, colors.ink)
                Text(" / $target g", style = type.label, color = colors.ink)
            }
        } else {
            Text(letter, style = type.smallMedium, color = tone)
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.Bottom) {
                OdometerNumber(eaten, type.macro, colors.ink)
                Text(" / $target g", style = type.label, color = colors.inkSecondary)
            }
        }
        Box(
            Modifier
                .padding(top = 6.dp)
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.track)
                .drawBehind {
                    val width = size.width * fraction
                    val start = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                    drawRect(tone, Offset(start, 0f), Size(width, size.height))
                },
        )
    }
}
