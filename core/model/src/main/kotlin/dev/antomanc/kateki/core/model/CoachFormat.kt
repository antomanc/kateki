package dev.antomanc.kateki.core.model

import java.math.MathContext
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** How the coach export writes names, units and numbers: English, short, no locale surprises. */
internal object CoachFormat {
    fun NutrientStatus.describe(): String {
        val unit = nutrient.unit.label()
        val amount = average?.let { "${amount(it)} $unit" } ?: "unknown"
        val against = reference?.let { " vs ${it.kind.name.lowercase()} ${amount(it.amount)} $unit" }.orEmpty()
        return "${nutrient.label()} ${standing.name.lowercase().replace('_', ' ')} ($amount a day$against)"
    }

    fun Nutrient.label(): String = key.replace('_', ' ')

    fun NutrientUnit.label(): String =
        when (this) {
            NutrientUnit.G -> "g"
            NutrientUnit.MG -> "mg"
            NutrientUnit.UG -> "µg"
        }

    fun DayOfWeek.short(): String = getDisplayName(TextStyle.SHORT, Locale.ENGLISH)

    fun one(value: Double): String = String.format(Locale.ROOT, "%.1f", value)

    fun signed(value: Double): String = String.format(Locale.ROOT, "%+.1f", value)

    /** Whole numbers above 10, otherwise up to two significant decimals. */
    fun amount(value: Double): String =
        if (value >= TEN) {
            value.roundToInt().toString()
        } else {
            value
                .toBigDecimal()
                .round(MathContext(2))
                .stripTrailingZeros()
                .toPlainString()
        }

    private const val TEN = 10.0
}
