package dev.antomanc.kateki.core.model

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** How the coach export writes names, units and numbers: English, short, no locale surprises. */
internal object CoachFormat {
    /**
     * The nutrient's standing with the numbers behind it: over an upper level compares what that
     * level counts (supplements alone for some) with the level; otherwise the average with the
     * reference. Food data covering only part of the week's energy says so.
     */
    fun NutrientStatus.describe(): String {
        val unit = nutrient.unit.label()
        val limit = reference?.upperLimit
        val numbers =
            if (standing == NutrientStanding.OVER_UPPER_LIMIT && limit != null) {
                val compared = if (limit.supplementsOnly) fromSupplements else average ?: 0.0
                val what = if (limit.supplementsOnly) "from supplements" else "a day"
                "${amount(compared)} $unit $what vs upper level ${amount(limit.amount)} $unit"
            } else {
                val value = average?.let { "${amount(it)} $unit" } ?: "unknown"
                value + " a day" + reference?.let { " vs ${it.kind.name.lowercase()} ${amount(it.amount)} $unit" }.orEmpty()
            }
        val partial = if (coverage < FULL_COVERAGE) ", food data for ${(coverage * PERCENT).roundToInt()} % of the energy" else ""
        return "${nutrient.label()} ${standing.name.lowercase().replace('_', ' ')} ($numbers$partial)"
    }

    /** Free text as one literal line: no line breaks, no Markdown, at most [max] characters. */
    fun plain(
        text: String,
        max: Int,
    ): String {
        val line = text.replace(WHITESPACE, " ").trim()
        val short = if (line.length > max) line.take(max - 1).trimEnd() + "…" else line
        return short.replace(MARKDOWN) { "\\${it.value}" }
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

    /** At most two decimals, no trailing zeros: 0.65 g/kg, 12 weeks, 13.39 %. */
    fun metric(value: Double): String =
        BigDecimal
            .valueOf(value)
            .setScale(2, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()

    fun twoDigits(value: Double): String = String.format(Locale.ROOT, "%.2f", value)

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

    private val WHITESPACE = Regex("\\s+")
    private val MARKDOWN = Regex("""[\\`*_\[\]#<>|~]""")
    private const val FULL_COVERAGE = 0.95
    private const val PERCENT = 100
    private const val TEN = 10.0
}
