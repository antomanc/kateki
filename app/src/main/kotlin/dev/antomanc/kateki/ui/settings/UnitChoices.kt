package dev.antomanc.kateki.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.BodyMass
import dev.antomanc.kateki.core.model.FoodMass
import dev.antomanc.kateki.core.model.MeasurementUnits
import dev.antomanc.kateki.core.model.Stature
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.Segment
import dev.antomanc.kateki.ui.components.SegmentedSwitch
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.LocalUnits
import dev.antomanc.kateki.ui.theme.KatekiTheme
import kotlinx.collections.immutable.persistentListOf

@Composable
internal fun UnitChoices(change: (MeasurementUnits) -> Unit) =
    Column {
        val units = LocalUnits.current
        UnitRow(stringResource(R.string.plan_weight), "kg", "lb", units.weight.ordinal) {
            change(units.copy(weight = BodyMass.entries[it]))
        }
        UnitRow(stringResource(R.string.plan_height), "cm", "ft / in", units.height.ordinal) {
            change(units.copy(height = Stature.entries[it]))
        }
        UnitRow(stringResource(R.string.food_mass), "g", "oz", units.food.ordinal) {
            change(units.copy(food = FoodMass.entries[it]))
        }
    }

@Composable
private fun UnitRow(label: String, metric: String, imperial: String, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = KatekiTheme.type.body, color = KatekiTheme.colors.ink, modifier = Modifier.weight(1f))
        SegmentedSwitch(
            segments = persistentListOf(Segment(metric), Segment(imperial)),
            selectedIndex = selected,
            onSelect = onSelect,
            showCheck = false,
        )
    }
}

/** Keep regional defaults visible without making three preference decisions a prerequisite. */
@Composable
internal fun ProfileUnits(change: (MeasurementUnits) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val units = LocalUnits.current
    val height = if (units.height == Stature.CM) "cm" else "ft / in"
    val colors = KatekiTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).pressScale { expanded = !expanded },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.settings_units),
            style = KatekiTheme.type.smallMedium,
            color = colors.ink,
            modifier = Modifier.weight(1f),
        )
        Text("${units.weight.symbol} · $height · ${units.food.symbol}", style = KatekiTheme.type.label, color = colors.inkSecondary)
        Icon(
            InkIcons.ChevronDown,
            null,
            Modifier.padding(start = 8.dp).size(16.dp).rotate(if (expanded) 180f else 0f),
            tint = colors.accent,
        )
    }
    if (expanded) UnitChoices(change)
}
