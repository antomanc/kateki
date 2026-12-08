package dev.antomanc.kateki.ui.trend

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val TickStepsKg = doubleArrayOf(0.5, 1.0, 2.0, 5.0, 10.0)
private const val MAX_INTERVALS = 4
private const val MIN_SPAN_KG = 1.0
private const val EDGE_PAD_KG = 0.1

/**
 * The weight chart's vertical scale: it runs from [min] to [max] in round [step]s (0,5, 1, 2, 5 or
 * 10 kg), at most four intervals for any real weight history, so the guide lines read
 * 74,5 · 75,0 · 75,5 rather than 74,37.
 */
internal class WeightAxis private constructor(
    val min: Double,
    val max: Double,
    val step: Double,
) {
    val ticks: List<Double>
        get() = (0..((max - min) / step).roundToInt()).map { min + it * step }

    /** Decimals a tick label needs: one for half kilos, none from a whole kilo up. */
    val decimals: Int get() = if (step < 1.0) 1 else 0

    companion object {
        fun of(
            lowestKg: Double,
            highestKg: Double,
        ): WeightAxis {
            var lo = lowestKg - EDGE_PAD_KG
            var hi = highestKg + EDGE_PAD_KG
            if (hi - lo < MIN_SPAN_KG) {
                val mid = (lo + hi) / 2
                lo = mid - MIN_SPAN_KG / 2
                hi = mid + MIN_SPAN_KG / 2
            }
            // The finest step that fits; past 40 kg of range the 10 kg step simply takes more lines.
            val step =
                TickStepsKg.firstOrNull { (ceil(hi / it) - floor(lo / it)) <= MAX_INTERVALS }
                    ?: TickStepsKg.last()
            return WeightAxis(floor(lo / step) * step, ceil(hi / step) * step, step)
        }
    }
}
