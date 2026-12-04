package dev.antomanc.kateki.eval

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EvalMetricsTest {
    @Test
    fun `reports MAE, MAPE and grounding rate`() {
        val report =
            EvalMetrics.report(
                listOf(
                    EvalCase("a", truthKcal = 500.0, estimatedKcal = 450.0, grounded = true),
                    EvalCase("b", truthKcal = 200.0, estimatedKcal = 250.0, grounded = false),
                ),
            )

        assertThat(report.maeKcal).isWithin(1e-9).of(50.0)
        assertThat(report.mapePercent).isWithin(1e-9).of(17.5)
        assertThat(report.groundingRatePercent).isWithin(1e-9).of(50.0)
    }
}
