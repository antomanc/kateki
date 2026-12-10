package dev.antomanc.kateki.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.roundToInt

/**
 * Collapsible list of scanned/labeled packaged products remembered for nutrition grounding.
 * Collapsed by default so Settings stays compact; expanding reveals each product's values per
 * 100 g and lets the user forget it (undoable from the toast).
 */
@Composable
internal fun FoodMemorySection(
    memories: ImmutableList<FoodMemory>,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val reducedMotion = LocalReducedMotion.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.settings_memory)
    val toggleLabel = stringResource(if (expanded) R.string.settings_memory_collapse else R.string.settings_memory_expand, memories.size)
    val rotation by animateFloatAsState(
        targetValue = if (expanded) CHEVRON_OPEN_DEGREES else 0f,
        animationSpec = Motion.settle(),
        label = "saved_products_chevron",
    )

    Column(modifier.padding(top = 18.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .pressScale(onClickLabel = toggleLabel) { expanded = !expanded }
                .testTag("saved_products_toggle"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = type.sectionItalic,
                color = colors.ink,
                modifier = Modifier.weight(1f),
            )
            Text(
                memories.size.toString(),
                style = type.label,
                color = colors.inkSecondary,
            )
            Spacer(Modifier.width(6.dp))
            Icon(
                InkIcons.ChevronRight,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(16.dp).rotate(if (reducedMotion) (if (expanded) CHEVRON_OPEN_DEGREES else 0f) else rotation),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(Motion.settle()) + expandVertically(Motion.settle()),
            exit = fadeOut(Motion.settle()) + shrinkVertically(Motion.settle()),
        ) {
            Column(Modifier.padding(top = 4.dp)) {
                Text(stringResource(R.string.settings_memory_body), style = type.small, color = colors.inkSecondary)
                Spacer(Modifier.height(8.dp))
                memories.forEachIndexed { index, memory ->
                    if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
                    SavedProductRow(memory = memory, onDelete = { onDelete(memory.canonicalKey) })
                }
            }
        }
    }
}

@Composable
private fun SavedProductRow(
    memory: FoodMemory,
    onDelete: () -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val per100 = memory.per100g
    val p = stringResource(R.string.macro_protein_letter)
    val c = stringResource(R.string.macro_carbs_letter)
    val f = stringResource(R.string.macro_fat_letter)
    val kcalUnit = stringResource(R.string.kcal_unit)
    val gUnit = stringResource(R.string.unit_g)
    val subtitle =
        "${formats.integer(per100.kcal.roundToInt())} $kcalUnit · " +
            "${per100.protein.roundToInt()} $p · " +
            "${per100.carbs.roundToInt()} $c · " +
            "${per100.fat.roundToInt()} $f / 100 $gUnit"
    val removeLabel = stringResource(R.string.memory_remove, memory.preferredName)
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(memory.preferredName, style = type.body, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = type.label, color = colors.inkSecondary, modifier = Modifier.padding(top = 2.dp))
        }
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .pressScale(onClickLabel = removeLabel, onClick = onDelete)
                .semantics { contentDescription = removeLabel }
                .testTag("memory_remove_${memory.canonicalKey}"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(InkIcons.Trash, contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

private const val CHEVRON_OPEN_DEGREES = 90f
