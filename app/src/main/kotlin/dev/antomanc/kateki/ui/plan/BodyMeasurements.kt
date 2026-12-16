package dev.antomanc.kateki.ui.plan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Stature
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.format.rememberFormats
import dev.antomanc.kateki.ui.theme.KatekiTheme

private val HeightRange = 120..230
private val FeetRange = 4..7
private val InchesRange = 0 until Stature.INCHES_PER_FOOT
private val RulerRange = 30.0..220.0

@Composable
internal fun BodyWeightValue(kg: Double, onChange: (Double) -> Unit, text: String? = null) {
    val formats = rememberFormats()
    val unit = formats.units.weight
    var editing by remember(unit) { mutableStateOf(false) }
    if (editing) {
        val requester = remember { FocusRequester() }
        var active by remember { mutableStateOf(false) }
        CommitNumberField(
            value = kg,
            format = formats::kilograms,
            parse = { parseKg(it, unit)?.takeIf { value -> value in RulerRange } },
            onCommit = { it?.let(onChange) },
            label = stringResource(R.string.plan_weight),
            decimal = true,
            suffix = unit.symbol,
            modifier =
                Modifier.width(124.dp).focusRequester(requester).onFocusChanged {
                    if (active && !it.isFocused) editing = false
                    active = it.isFocused
                },
        )
        LaunchedEffect(Unit) { requester.requestFocus() }
    } else {
        Text(
            text ?: "${formats.kilograms(kg)} ${unit.symbol}",
            style = KatekiTheme.type.macro,
            color = KatekiTheme.colors.ink,
            modifier = Modifier.pressScale { editing = true }.testTag("weight_value"),
        )
    }
}

@Composable
internal fun HeightInput(cm: Int?, onHeight: (Int?) -> Unit, modifier: Modifier = Modifier) {
    if (rememberFormats().units.height == Stature.CM) {
        IntField(
            label = stringResource(R.string.plan_height),
            value = cm,
            range = HeightRange,
            onCommit = onHeight,
            allowEmpty = true,
            suffix = "cm",
            modifier = modifier.testTag("plan_height"),
        )
        return
    }
    val total = cm?.let(Stature::inches)
    var feet by remember(cm) { mutableStateOf(total?.div(Stature.INCHES_PER_FOOT)) }
    var inches by remember(cm) { mutableStateOf(total?.rem(Stature.INCHES_PER_FOOT)) }

    fun save() {
        val value = feet?.let { Stature.centimeters(it, inches ?: 0) }
        if (value != null && value !in HeightRange) {
            feet = total?.div(Stature.INCHES_PER_FOOT)
            inches = total?.rem(Stature.INCHES_PER_FOOT)
        } else {
            onHeight(value)
        }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IntField(
            stringResource(R.string.height_feet),
            feet,
            FeetRange,
            {
                feet = it
                save()
            },
            Modifier.weight(1f).testTag("plan_feet"),
            allowEmpty = true,
            suffix = "ft",
        )
        IntField(
            stringResource(R.string.height_inches),
            inches,
            if (feet == FeetRange.last) 0..6 else InchesRange,
            {
                inches = it
                save()
            },
            Modifier.weight(1f).testTag("plan_inches"),
            allowEmpty = true,
            suffix = "in",
        )
    }
}
