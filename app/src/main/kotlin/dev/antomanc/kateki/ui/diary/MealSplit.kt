package dev.antomanc.kateki.ui.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.NutritionCalculator
import dev.antomanc.kateki.core.model.Portions
import dev.antomanc.kateki.ui.components.InkButton
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.OdometerNumber
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.shared.PillField
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.roundToInt

private const val DEFAULT_SERVINGS = 4

/** How the batch is divided: into equal servings, or by the weighed portion out of the weighed batch. */
sealed interface SplitMode {
    data object ByServings : SplitMode

    data object ByWeight : SplitMode

    companion object {
        /** In the order of the switch's segments. */
        val entries: List<SplitMode> = listOf(ByServings, ByWeight)

        val Saver: Saver<SplitMode, Int> = Saver(save = { entries.indexOf(it) }, restore = { entries.getOrElse(it) { ByServings } })
    }
}

/**
 * Batch cooking: the meal was the whole pot or tray. Split it into equal servings, or by the
 * weighed portion out of the weighed batch, and see the portion's kcal before confirming.
 */
@Composable
fun MealSplit(
    items: ImmutableList<MealItem>,
    onSplit: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val formats = rememberFormats()
    val unit = formats.units.food
    val batch = unit.display(items.sumOf { it.grams })
    var mode by rememberSaveable(stateSaver = SplitMode.Saver) { mutableStateOf<SplitMode>(SplitMode.ByServings) }
    var servings by rememberSaveable { mutableIntStateOf(DEFAULT_SERVINGS) }
    // The weighed batch starts from the meal's own grams, and follows them when they change.
    var total by rememberSaveable(batch) { mutableStateOf(unit.input(items.sumOf { it.grams })) }
    var portion by rememberSaveable(batch) { mutableStateOf(unit.input(items.sumOf { it.grams } / DEFAULT_SERVINGS)) }
    val share =
        when (mode) {
            SplitMode.ByWeight -> Portions.ofWeights(portion.amount(), total.amount())
            SplitMode.ByServings -> Portions.ofServings(servings)
        }
    Column(modifier) {
        Text(stringResource(R.string.split_title), style = type.sectionItalic, color = colors.ink)
        Text(
            stringResource(R.string.split_body),
            style = type.small,
            color = colors.inkSecondary,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        SegmentedSwitch(
            segments =
                persistentListOf(
                    Segment(stringResource(R.string.split_by_servings)),
                    Segment(stringResource(R.string.split_by_weight)),
                ),
            selectedIndex = SplitMode.entries.indexOf(mode),
            onSelect = { mode = SplitMode.entries[it] },
            showCheck = false,
        )
        Spacer(Modifier.height(14.dp))
        if (mode == SplitMode.ByWeight) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LabeledNumber(stringResource(R.string.split_total, unit.symbol), total, { total = it }, Modifier.weight(1f))
                LabeledNumber(stringResource(R.string.split_portion, unit.symbol), portion, { portion = it }, Modifier.weight(1f))
            }
        } else {
            ServingsStepper(servings) { servings = it }
        }
        val kcal = share?.let { NutritionCalculator.mealTotals(Portions.scale(items, it)).kcal }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (kcal == null) stringResource(R.string.split_invalid) else stringResource(R.string.split_preview, kcal),
                style = type.small,
                color = if (kcal == null) colors.error else colors.inkSecondary,
                modifier = Modifier.weight(1f),
            )
            InkButton(
                label = stringResource(R.string.split_confirm),
                onClick = { share?.let(onSplit) },
                enabled = share != null,
            )
        }
    }
}

@Composable
private fun ServingsStepper(
    servings: Int,
    onChange: (Int) -> Unit,
) {
    val colors = KatekiTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton(InkIcons.Minus, stringResource(R.string.split_fewer), enabled = servings > Portions.MIN_SERVINGS) {
            onChange(servings - 1)
        }
        Box(Modifier.widthIn(min = 56.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            OdometerNumber(servings, KatekiTheme.type.headline, colors.ink)
        }
        StepButton(InkIcons.Plus, stringResource(R.string.split_more), enabled = servings < Portions.MAX_SERVINGS) {
            onChange(servings + 1)
        }
        Spacer(Modifier.width(12.dp))
        val unit = stringResource(R.string.split_servings)
        Text(
            unit,
            style = KatekiTheme.type.body,
            color = colors.inkSecondary,
            modifier = Modifier.semantics { contentDescription = "$servings $unit" },
        )
    }
}

@Composable
private fun StepButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = KatekiTheme.colors
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .pressScale(enabled = enabled, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) colors.ink else colors.hairline, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun LabeledNumber(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(label, style = KatekiTheme.type.label, color = KatekiTheme.colors.inkSecondary, maxLines = 1)
        Spacer(Modifier.height(6.dp))
        PillField(
            value,
            { if (QuantityPattern.matches(it)) onValue(it) },
            "",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
    }
}

private fun String.amount(): Double = replace(',', '.').toDoubleOrNull() ?: 0.0
