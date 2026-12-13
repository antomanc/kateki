package dev.antomanc.kateki.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Locale-aware number and date formatting: "1.352" and "12,7" in Italian, "1,352" and "12.7" in English. */
@Immutable
class Formats(
    val locale: Locale,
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
    fun kilograms(value: Double): String = String.format(locale, "%.1f", value)

    /** At most two decimals: "0,25", "0,4". */
    fun decimal2(value: Double): String = twoDecimals.format(value)

    fun time(value: LocalTime): String = time.format(value)

    /** "4 dic" / "4 Dec": the header pairs it with "Oggi", "Ieri" or the weekday. */
    fun dayMonth(value: LocalDate): String = dayMonth.format(value).removeSuffix(".")

    fun shortWeekday(value: LocalDate): String = shortWeekday.format(value).removeSuffix(".").replaceFirstChar { it.titlecase(locale) }

    fun weekday(value: LocalDate): String = weekday.format(value).replaceFirstChar { it.titlecase(locale) }
}

@Composable
fun rememberFormats(): Formats {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { Formats(locale) }
}
