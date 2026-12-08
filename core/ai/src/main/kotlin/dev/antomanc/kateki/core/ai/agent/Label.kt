package dev.antomanc.kateki.core.ai.agent

import dev.antomanc.kateki.core.model.DietClass
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutrientUnit
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionLabel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/** The label call's answer: one column of the table as printed, and the grams it refers to. */
internal object LabelSchema {
    const val SALT = "salt"

    private val nutrientKeys = Nutrient.entries.map { it.key } + SALT

    /** Every key the label may report, with its unit, for the prompt. */
    val nutrientList: String =
        (Nutrient.entries.map { "${it.key} (${it.unit.symbol})" } + "$SALT (g)").joinToString(", ")

    val schema: JsonObject =
        Schema.obj(
            "readable" to Schema.boolean("False when the photo shows no legible nutrition facts table."),
            "name" to Schema.string("The product's name, short."),
            "brand" to Schema.string("Brand as printed, else empty."),
            "column_grams" to Schema.number("Grams the column read refers to: 100 for per 100 g or 100 ml, else the serving size."),
            "kcal" to Schema.number(),
            "protein" to Schema.number(),
            "carbs" to Schema.number(),
            "fat" to Schema.number(),
            "nutrients" to
                Schema.array(
                    Schema.obj(
                        "key" to Schema.enum(nutrientKeys),
                        "amount" to Schema.number("In the unit listed for the key, from the same column."),
                    ),
                ),
            "serving_grams" to Schema.number("The declared serving in grams, or 0 when the label states none."),
            "diet_class" to Schema.enum(DietClass.entries.map { it.name }),
        )

    private val NutrientUnit.symbol: String
        get() =
            when (this) {
                NutrientUnit.G -> "g"
                NutrientUnit.MG -> "mg"
                NutrientUnit.UG -> "µg"
            }
}

/**
 * Reads the label answer leniently, like [DraftParser], and scales the column it read to 100 g.
 * Null when the model did not say the table is readable, gave no column size, left out energy or
 * a macro (a printed zero is a number; a missing one is not), or named nothing: a label read is
 * cached and reused offline, so a guess never fills a gap.
 */
internal object LabelParser {
    fun parse(text: String): NutritionLabel? {
        val root = outermostObject(text) ?: return null
        if ((root["readable"] as? JsonPrimitive)?.booleanOrNull != true) return null
        val column = root.number("column_grams")
        if (column <= 0.0 || column > MAX_GRAMS) return null
        val brand = root.text("brand").ifBlank { null }
        val name = root.text("name").ifBlank { brand } ?: return null
        val scale = HUNDRED / column
        val printed = listOf("kcal", "protein", "carbs", "fat").map { root.printedAmount(it) ?: return null }
        val per100g = Nutrients(printed[0], printed[1], printed[2], printed[3]) * scale
        return NutritionLabel(
            name = name,
            brand = brand,
            per100g = per100g,
            micronutrientsPer100g = nutrients(root["nutrients"] as? JsonArray, scale),
            servingGrams = root.number("serving_grams").takeIf { it > 0.0 && it <= MAX_GRAMS },
            dietClass = DietClass.entries.firstOrNull { it.name == root.text("diet_class").uppercase() } ?: DietClass.OMNIVORE,
        )
    }

    /** A finite, non-negative number the model wrote for [key]; null when it left the field out. */
    private fun JsonObject.printedAmount(key: String): Double? =
        (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() && it >= 0.0 }

    /**
     * The printed rows per 100 g. Salt becomes sodium (salt = sodium × 2.5) unless sodium is
     * printed too; a negative amount, or one heavier than the 100 g it is part of, is a misread
     * and left out, so the nutrient stays unknown.
     */

    private fun nutrients(
        rows: JsonArray?,
        scale: Double,
    ): Micronutrients {
        val printed =
            rows
                .orEmpty()
                .mapNotNull { it as? JsonObject }
                .mapNotNull { row ->
                    val amount = (row["amount"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
                    amount?.let { row.text("key") to it * scale }
                }.toMap()
        val amounts =
            printed
                .mapNotNull { (key, amount) -> Nutrient.fromKey(key)?.let { it to amount } }
                .toMap()
                .toMutableMap()
        val salt = printed[LabelSchema.SALT]
        if (salt != null && Nutrient.SODIUM !in amounts) amounts[Nutrient.SODIUM] = salt / Nutrient.SALT_PER_SODIUM * MG_PER_G
        return Micronutrients(amounts.filter { (nutrient, amount) -> grams(nutrient, amount) <= HUNDRED })
    }

    private fun grams(
        nutrient: Nutrient,
        amount: Double,
    ): Double =
        when (nutrient.unit) {
            NutrientUnit.G -> amount
            NutrientUnit.MG -> amount / MG_PER_G
            NutrientUnit.UG -> amount / (MG_PER_G * MG_PER_G)
        }

    private const val HUNDRED = 100.0
    private const val MG_PER_G = 1_000.0

    /** No serving or column is larger than this; anything above is a unit mistake. */
    private const val MAX_GRAMS = 3_000.0
}
