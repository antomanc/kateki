package dev.antomanc.kateki.eval

import kotlin.math.abs

/** One weighed meal of the golden set and what an engine estimated for it (SPEC §6). */
data class EvalCase(
    val id: String,
    val truthKcal: Double,
    val estimatedKcal: Double,
    val grounded: Boolean,
)

data class EvalReport(
    val cases: Int,
    val maeKcal: Double,
    val mapePercent: Double,
    val groundingRatePercent: Double,
)

/** Metrics the `:eval` harness reports. The CLI and golden set arrive in Milestone 2. */
object EvalMetrics {
    private const val PERCENT = 100.0

    fun report(cases: List<EvalCase>): EvalReport {
        require(cases.isNotEmpty()) { "The golden set is empty" }
        val errors = cases.map { abs(it.estimatedKcal - it.truthKcal) }
        val mape = cases.filter { it.truthKcal > 0 }.map { abs(it.estimatedKcal - it.truthKcal) / it.truthKcal * PERCENT }
        return EvalReport(
            cases = cases.size,
            maeKcal = errors.average(),
            mapePercent = if (mape.isEmpty()) 0.0 else mape.average(),
            groundingRatePercent = cases.count { it.grounded } * PERCENT / cases.size,
        )
    }
}
