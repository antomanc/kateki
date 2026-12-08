package dev.antomanc.kateki.ui.trend

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutrientGroup
import dev.antomanc.kateki.core.model.NutrientUnit
import dev.antomanc.kateki.ui.format.Formats
import kotlin.math.roundToInt

@Composable
internal fun nutrientName(nutrient: Nutrient): String = stringResource(nutrientNames.getValue(nutrient))

@Composable
internal fun nutrientGroupName(group: NutrientGroup): String =
    stringResource(
        when (group) {
            NutrientGroup.CARBS -> R.string.nutrient_group_carbs
            NutrientGroup.FATS -> R.string.nutrient_group_fats
            NutrientGroup.MINERALS -> R.string.nutrient_group_minerals
            NutrientGroup.VITAMINS -> R.string.nutrient_group_vitamins
            NutrientGroup.OTHER -> R.string.nutrient_group_other
        },
    )

@Composable
internal fun unitSymbol(unit: NutrientUnit): String =
    stringResource(
        when (unit) {
            NutrientUnit.G -> R.string.unit_g
            NutrientUnit.MG -> R.string.unit_mg
            NutrientUnit.UG -> R.string.unit_ug
        },
    )

private const val WHOLE_FROM = 100.0
private const val ONE_DECIMAL_FROM = 1.0

/** As many digits as the size deserves: "212", "12,7", "0,38". */
internal fun Formats.amount(value: Double): String =
    when {
        value >= WHOLE_FROM -> integer(value.roundToInt())
        value >= ONE_DECIMAL_FROM -> decimal(value)
        else -> decimal2(value)
    }

private val nutrientNames =
    mapOf(
        Nutrient.FIBER to R.string.nutrient_fiber,
        Nutrient.SUGARS to R.string.nutrient_sugars,
        Nutrient.SATURATED_FAT to R.string.nutrient_saturated_fat,
        Nutrient.MONOUNSATURATED_FAT to R.string.nutrient_monounsaturated_fat,
        Nutrient.POLYUNSATURATED_FAT to R.string.nutrient_polyunsaturated_fat,
        Nutrient.ALA to R.string.nutrient_ala,
        Nutrient.EPA to R.string.nutrient_epa,
        Nutrient.DHA to R.string.nutrient_dha,
        Nutrient.CHOLESTEROL to R.string.nutrient_cholesterol,
        Nutrient.SODIUM to R.string.nutrient_sodium,
        Nutrient.POTASSIUM to R.string.nutrient_potassium,
        Nutrient.CALCIUM to R.string.nutrient_calcium,
        Nutrient.IRON to R.string.nutrient_iron,
        Nutrient.MAGNESIUM to R.string.nutrient_magnesium,
        Nutrient.PHOSPHORUS to R.string.nutrient_phosphorus,
        Nutrient.ZINC to R.string.nutrient_zinc,
        Nutrient.COPPER to R.string.nutrient_copper,
        Nutrient.MANGANESE to R.string.nutrient_manganese,
        Nutrient.SELENIUM to R.string.nutrient_selenium,
        Nutrient.VITAMIN_A to R.string.nutrient_vitamin_a,
        Nutrient.VITAMIN_C to R.string.nutrient_vitamin_c,
        Nutrient.VITAMIN_D to R.string.nutrient_vitamin_d,
        Nutrient.VITAMIN_E to R.string.nutrient_vitamin_e,
        Nutrient.VITAMIN_K to R.string.nutrient_vitamin_k,
        Nutrient.THIAMIN to R.string.nutrient_thiamin,
        Nutrient.RIBOFLAVIN to R.string.nutrient_riboflavin,
        Nutrient.NIACIN to R.string.nutrient_niacin,
        Nutrient.PANTOTHENIC_ACID to R.string.nutrient_pantothenic_acid,
        Nutrient.VITAMIN_B6 to R.string.nutrient_vitamin_b6,
        Nutrient.FOLATE to R.string.nutrient_folate,
        Nutrient.VITAMIN_B12 to R.string.nutrient_vitamin_b12,
        Nutrient.CHOLINE to R.string.nutrient_choline,
        Nutrient.CAFFEINE to R.string.nutrient_caffeine,
        Nutrient.ALCOHOL to R.string.nutrient_alcohol,
    )
