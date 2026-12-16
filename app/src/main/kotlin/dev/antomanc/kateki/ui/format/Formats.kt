package dev.antomanc.kateki.ui.format

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import dev.antomanc.kateki.core.model.FoodMass
import dev.antomanc.kateki.core.model.MeasurementUnits
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Locale-aware number and date formatting: "1.352" and "12,7" in Italian, "1,352" and "12.7" in English. */
@Immutable
class Formats(
    val locale: Locale,
    val units: MeasurementUnits = MeasurementUnits(),
) {
    private val integer = NumberFormat.getIntegerInstance(locale)
    private val oneDecimal =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 1
        }
    private val twoDecimals =
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 2
        }
    private val time = DateTimeFormatter.ofPattern("HH:mm", locale)
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", locale)
    private val shortWeekday = DateTimeFormatter.ofPattern("EEE", locale)
    private val weekday = DateTimeFormatter.ofPattern("EEEE", locale)

    fun integer(value: Int): String = integer.format(value)

    /** At most one decimal, and none when it is zero: "24", "12,7". */
    fun decimal(value: Double): String = oneDecimal.format(value)

    /** A body weight, always with one decimal so readings line up: "75,0", "74,8". */
    fun kilograms(value: Double): String = String.format(locale, "%.1f", units.weight.display(value))

    fun mass(value: Double): String = decimal(units.weight.display(value))

    fun rate(value: Double): String = decimal2(units.weight.display(value))

    fun portion(grams: Double, unit: FoodMass = units.food): String = decimal2(unit.display(grams)) + " " + unit.symbol

    /** At most two decimals: "0,25", "0,4". */
    fun decimal2(value: Double): String = twoDecimals.format(value)

    fun time(value: LocalTime): String = time.format(value)

    /** "4 dic" / "4 Dec": the header pairs it with "Oggi", "Ieri" or the weekday. */
    fun dayMonth(value: LocalDate): String = dayMonth.format(value).removeSuffix(".")

    fun shortWeekday(value: LocalDate): String = shortWeekday.format(value).removeSuffix(".").replaceFirstChar { it.titlecase(locale) }

    fun weekday(value: LocalDate): String = weekday.format(value).replaceFirstChar { it.titlecase(locale) }
}

internal val LocalUnits = staticCompositionLocalOf { MeasurementUnits() }

@Composable
fun rememberFormats(): Formats {
    val locale = LocalConfiguration.current.locales[0]
    val units = LocalUnits.current
    return remember(locale, units) { Formats(locale, units) }
}

/** The mass symbol is the final indexed argument in each translated weight string. */
@Composable
internal fun weightString(
    @StringRes id: Int,
    vararg values: Any,
): String =
    stringResource(id, *values, LocalUnits.current.weight.symbol)

@Composable
internal fun glycogenRange(): String {
    val formats = rememberFormats()
    return "${formats.mass(0.5)}–${formats.mass(1.5)} ${formats.units.weight.symbol}"
}

internal fun Formats.axisWeight(kg: Double, decimals: Int): String = String.format(locale, "%.${decimals}f", units.weight.display(kg))
