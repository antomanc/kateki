package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PhaseMacrosTest {
    @Test
    fun `a cut keeps protein high and fat over its floors`() {
        // 2.2 g/kg × 80 = 176 g; fat by style 2000 × 0.30 / 9 = 67 g, over 0.65 g/kg and 20 %.
        val cut = MacroPlanner.recommendedMacros(2000, MacroContext(PhaseKind.CUT, 80.0))
        assertThat(cut).isEqualTo(Targets(kcal = 2000, protein = 176, carbs = 173, fat = 67))

        // A lower-fat style still keeps 0.65 g/kg: 58.5 g at 90 kg.
        val lean = MacroPlanner.recommendedMacros(1600, MacroContext(PhaseKind.CUT, 90.0, style = MacroStyle.LOWER_FAT))
        assertThat(lean.protein).isEqualTo(198)
        assertThat(lean.fat).isEqualTo(59)
    }

    @Test
    fun `with body fat known a cut's protein follows fat-free mass within bounds`() {
        fun perKg(bodyFat: Double) = MacroPlanner.recommendedProteinPerKg(PhaseKind.CUT, BodyProfile(bodyFatPct = bodyFat), 80.0)

        // 20 %: 64 kg lean × 2.5 = 160 g, 2.0 g/kg.
        assertThat(perKg(20.0)).isWithin(1e-9).of(2.0)
        assertThat(perKg(10.0)).isWithin(1e-9).of(2.25)
        assertThat(perKg(40.0)).isWithin(1e-9).of(1.8)
        assertThat(MacroPlanner.recommendedProteinPerKg(PhaseKind.CUT, BodyProfile(), 80.0)).isEqualTo(2.2)
        assertThat(MacroPlanner.recommendedProteinPerKg(PhaseKind.BULK, BodyProfile(bodyFatPct = 15.0), 80.0)).isEqualTo(1.8)
        assertThat(MacroPlanner.recommendedProteinPerKg(PhaseKind.MAINTAIN, BodyProfile(), 80.0)).isEqualTo(1.8)
    }

    @Test
    fun `bulk and maintenance put the surplus into carbs`() {
        val bulk = MacroPlanner.recommendedMacros(3000, MacroContext(PhaseKind.BULK, 80.0))
        assertThat(bulk).isEqualTo(Targets(kcal = 3000, protein = 144, carbs = 381, fat = 100))

        val maintain = MacroPlanner.recommendedMacros(2600, MacroContext(PhaseKind.MAINTAIN, 80.0, style = MacroStyle.LOWER_FAT))
        val surplus = MacroPlanner.recommendedMacros(2900, MacroContext(PhaseKind.BULK, 80.0, style = MacroStyle.LOWER_FAT))
        assertThat(surplus.protein).isEqualTo(maintain.protein)
        assertThat(surplus.carbs - maintain.carbs).isGreaterThan(surplus.fat - maintain.fat)
    }

    @Test
    fun `a diet break keeps the cut's protein and fat and adds carbs`() {
        val pre = Targets(kcal = 2000, protein = 176, carbs = 173, fat = 67)
        val context = MacroContext(PhaseKind.CUT, 80.0, isDietBreak = true, preBreakTargets = pre)

        assertThat(MacroPlanner.recommendedMacros(2600, context)).isEqualTo(Targets(kcal = 2600, protein = 176, carbs = 323, fat = 67))
        // Less energy than the protein and fat need: carbs reach zero, never below.
        assertThat(MacroPlanner.recommendedMacros(1200, context).carbs).isEqualTo(0)
        // Without the cut's targets the break still eats like a cut on more energy.
        assertThat(MacroPlanner.recommendedMacros(2600, context.copy(preBreakTargets = null)).protein).isEqualTo(176)
    }

    @Test
    fun `the hard floor is 1200 kcal or the energy availability floor on fat-free mass`() {
        assertThat(EnergyMath.hardFloorKcal(BodyProfile(Sex.MALE), 90.0)).isEqualTo(1200)
        // 76.5 kg lean × 25 kcal.
        assertThat(EnergyMath.hardFloorKcal(BodyProfile(Sex.MALE, bodyFatPct = 15.0), 90.0)).isEqualTo(1913)
        // 45 kg lean × 30 kcal.
        assertThat(EnergyMath.hardFloorKcal(BodyProfile(Sex.FEMALE, bodyFatPct = 25.0), 60.0)).isEqualTo(1350)
        assertThat(EnergyMath.hardFloorKcal(BodyProfile(Sex.FEMALE, bodyFatPct = 30.0), 50.0)).isEqualTo(1200)
    }
}
