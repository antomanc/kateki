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
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }
    private val time = DateTimeFormatter.ofPattern("HH:mm", locale)
    private val longDate = DateTimeFormatter.ofPattern("EEEE d MMMM", locale)
    private val shortDate = DateTimeFormatter.ofPattern("EEE d MMM", locale)
    private val weekday = DateTimeFormatter.ofPattern("EEEE", locale)

    fun integer(value: Int): String = integer.format(value)

    fun decimal(value: Double): String = oneDecimal.format(value)

    fun time(value: LocalTime): String = time.format(value)

    fun date(
        value: LocalDate,
        short: Boolean,
    ): String = (if (short) shortDate else longDate).format(value).removeSuffix(".")

    fun weekday(value: LocalDate): String = weekday.format(value).replaceFirstChar { it.titlecase(locale) }
}

@Composable
fun rememberFormats(): Formats {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { Formats(locale) }
}
