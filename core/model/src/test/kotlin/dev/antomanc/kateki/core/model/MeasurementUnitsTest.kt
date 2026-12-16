package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MeasurementUnitsTest {
    @Test
    fun foodMassFollowsRegionIndependently() {
        assertThat(MeasurementUnits.forRegion("US")).isEqualTo(MeasurementUnits(BodyMass.LB, Stature.FEET_INCHES, FoodMass.OZ))
        assertThat(MeasurementUnits.forRegion("CA")).isEqualTo(MeasurementUnits(BodyMass.LB, Stature.FEET_INCHES, FoodMass.G))
        assertThat(MeasurementUnits.forRegion("IT")).isEqualTo(MeasurementUnits())
    }

    @Test
    fun weighedFoodsUseExactMassConversionsAndRejectVolumeAndOutOfBounds() {
        val items = requireNotNull(WeighedFood.parse("2,5 oz oats + apples 1 lb + 5g oil"))
        assertThat(items.map { it.grams }).containsExactly(70.8738078125, 453.59237, 5.0).inOrder()
        assertThat(WeighedFood.parse("7 lbs apples")).isNull()
        assertThat(WeighedFood.parse("2 fl oz juice")).isNull()
        assertThat(WeighedFood.parse("2oz oil 3g")).isNull()
    }

    @Test
    fun heightRoundsOnlyAtTheCentimeterBoundary() {
        assertThat(Stature.centimeters(5, 11)).isEqualTo(180)
        assertThat(Stature.inches(180)).isEqualTo(71)
        assertThat(Stature.inches(183)).isEqualTo(72)
    }
}
