package dev.antomanc.kateki.core.model

import kotlin.math.roundToInt

private const val KG_PER_POUND = 0.45359237
private const val GRAMS_PER_OUNCE = 28.349523125

enum class BodyMass(val symbol: String, val kilograms: Double) {
    KG("kg", 1.0),
    LB("lb", KG_PER_POUND),
    ;

    fun display(kg: Double): Double = kg / kilograms

    fun toKg(value: Double): Double = value * kilograms
}

enum class FoodMass(val symbol: String, val grams: Double) {
    G("g", 1.0),
    OZ("oz", GRAMS_PER_OUNCE),
    ;

    fun display(value: Double): Double = value / grams
}

enum class Stature {
    CM,
    FEET_INCHES,
    ;

    companion object {
        const val INCHES_PER_FOOT = 12
        private const val CM_PER_INCH = 2.54

        fun inches(cm: Int): Int = (cm / CM_PER_INCH).roundToInt()

        fun centimeters(feet: Int, inches: Int): Int =
            ((feet * INCHES_PER_FOOT + inches) * CM_PER_INCH).roundToInt()
    }
}

/** Personal display choices. Synced records and notebook backups always use metric values. */
data class MeasurementUnits(
    val weight: BodyMass = BodyMass.KG,
    val height: Stature = Stature.CM,
    val food: FoodMass = FoodMass.G,
) {
    companion object {
        fun forRegion(country: String): MeasurementUnits =
            when (country) {
                "US" -> MeasurementUnits(BodyMass.LB, Stature.FEET_INCHES, FoodMass.OZ)
                "CA" -> MeasurementUnits(BodyMass.LB, Stature.FEET_INCHES)
                else -> MeasurementUnits()
            }
    }
}
