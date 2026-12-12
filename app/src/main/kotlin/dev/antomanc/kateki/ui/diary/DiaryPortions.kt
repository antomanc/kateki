package dev.antomanc.kateki.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion

/** Keep the kcal edge fixed. A single food goes straight to its ruler, a recipe unfolds in place. */
@Composable
internal fun DiaryAmounts(
    meal: Meal,
    peer: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onEdit: (Long) -> Unit,
) {
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    val single = meal.items.singleOrNull()
    val action =
        when {
            single != null -> stringResource(R.string.item_grams_ruler, single.name)
            expanded -> stringResource(R.string.diary_hide_portions, meal.title)
            else -> stringResource(R.string.diary_show_portions, meal.title)
        }
    Column(
        Modifier
            .widthIn(min = 48.dp)
            .pressScale(enabled = meal.items.isNotEmpty(), onClickLabel = action) {
                if (single != null) onEdit(single.id) else onToggle()
            }.testTag("diary_amounts_${meal.id}"),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(if (peer) 2.dp else 4.dp),
    ) {
        if (peer) {
            Text(formats.integer(meal.totalKcalRounded), style = type.labelMedium, color = colors.ink)
        } else {
            OdometerNumber(meal.totalKcalRounded, type.rowKcal, colors.ink)
        }
        if (meal.items.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (single == null) {
                    val angle = if (expanded) -90f else 90f
                    val rotation by animateFloatAsState(angle, Motion.settle(), label = "portions")
                    Icon(
                        InkIcons.ChevronRight,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(12.dp).rotate(if (LocalReducedMotion.current) angle else rotation),
                    )
                }
                Text("${formats.decimal(meal.items.sumOf { it.grams })} g", style = type.label, color = colors.inkSecondary)
            }
        }
    }
}

@Composable
internal fun DiaryPortions(
    meal: Meal,
    expanded: Boolean,
    onEdit: (Long) -> Unit,
) {
    if (meal.items.size < 2) return
    if (LocalReducedMotion.current) {
        if (expanded) IngredientWeights(meal, onEdit)
    } else {
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(Motion.settle(), expandFrom = Alignment.Top) + fadeIn(Motion.ease(180)),
            exit = shrinkVertically(Motion.settle(), shrinkTowards = Alignment.Top) + fadeOut(Motion.ease(120)),
        ) { IngredientWeights(meal, onEdit) }
    }
}

@Composable
private fun IngredientWeights(
    meal: Meal,
    onEdit: (Long) -> Unit,
) {
    val type = KatekiTheme.type
    val colors = KatekiTheme.colors
    val formats = rememberFormats()
    Column(Modifier.padding(top = 4.dp)) {
        meal.items.forEach { item ->
            val edit = stringResource(R.string.item_grams_ruler, item.name)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .pressScale(onClickLabel = edit) { onEdit(item.id) }
                    .testTag("diary_ingredient_${meal.id}_${item.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(item.name, style = type.small, color = colors.inkSecondary, modifier = Modifier.weight(1f))
                item.weightState.badge()?.let { Text(it, style = type.label, color = colors.inkSecondary) }
                Text("${formats.decimal(item.grams)} g", style = type.labelMedium, color = colors.ink)
            }
        }
    }
}
