package dev.antomanc.kateki.core.model

/** A daily amount to reach (EFSA PRI or AI) or to stay under (a limit). */
enum class ReferenceKind { TARGET, LIMIT }

/**
 * EFSA's tolerable upper intake level. Some apply only to what supplements add (magnesium,
 * folic acid), since food alone never reaches them.
 */
data class UpperLimit(
    val amount: Double,
    val supplementsOnly: Boolean = false,
)

/** What one nutrient is measured against, per day, in the nutrient's unit. */
data class NutrientReference(
    val nutrient: Nutrient,
    val kind: ReferenceKind,
    val amount: Double,
    val upperLimit: UpperLimit? = null,
)

/**
 * Daily references for an adult (SPEC §3.4): EFSA's dietary reference values (PRI where there
 * is one, else AI), by sex and age from the body profile. Without a sex the higher of the two
 * applies; without an age, the adult values from 25. Saturated fat has no EFSA number ("as low
 * as possible"), so it takes WHO's limit of 10 % of the energy eaten. WHO's sugar limit is for
 * free sugars, while the tables report total sugars (fruit and milk included), so sugars take
 * the EU reference intake for total sugars, 90 g (Regulation 1169/2011, Annex XIII). Sodium
 * takes EFSA's 2 g, caffeine its 400 mg safe intake. Nutrients without a sound reference here
 * (niacin, which EFSA counts with tryptophan; vitamin A, which EFSA counts in retinol
 * equivalents while the tables give retinol activity equivalents, half as much for carotenes, so
 * a plant-based week would read low; the separate omega-3s; cholesterol; alcohol)
 * have none and are shown as plain amounts.
 *
 * EFSA, Dietary Reference Values for nutrients, Summary report (2017, updated 2019), and the
 * 2023–2024 opinions on the ULs of vitamin B6, selenium and vitamin D.
 */
object NutrientReferences {
    /** Iron needs drop at menopause; EFSA gives both values, the age stands in for it. */
    private const val MENOPAUSE_AGE = 50
    private const val YOUNG_ADULT_UNTIL = 24
    private const val EU_TOTAL_SUGARS_G = 90.0
    private const val WHO_SATURATED_SHARE = 0.10
    private const val ALA_ENERGY_SHARE = 0.005
    private const val KCAL_PER_G_FAT = 9.0
    private const val MJ_PER_KCAL = 0.004184
    private const val THIAMIN_MG_PER_MJ = 0.1

    /** EFSA's 2023 acceptable daily intake of copper, per kg of body weight; without a weight, the older 5 mg. */
    private const val COPPER_ADI_MG_PER_KG = 0.07
    private const val COPPER_UL_MG = 5.0

    /**
     * The references for [sex] at [age], for a day of [kcal] (the energy actually eaten, which
     * scales the shares of energy) and a body of [weightKg], which sets copper's safe intake.
     * Plant-based diets carry more phytate, which raises the zinc
     * EFSA asks for.
     */
    fun forPerson(
        sex: Sex?,
        age: Int?,
        diet: DietaryProfile,
        kcal: Double,
        weightKg: Double? = null,
    ): Map<Nutrient, NutrientReference> {
        val male = sex == Sex.MALE
        val female = sex == Sex.FEMALE
        val years = age ?: Int.MAX_VALUE

        /** The man's value, the woman's, or the higher one when the sex is not given. */
        fun bySex(
            man: Double,
            woman: Double,
        ) = when {
            male -> man
            female -> woman
            else -> maxOf(man, woman)
        }
        val plantBased = diet == DietaryProfile.VEGAN || diet == DietaryProfile.VEGETARIAN
        // Zinc PRI at a phytate intake of 600 mg a day, or 900 mg for plant-based diets.
        val zinc = if (plantBased) bySex(14.0, 11.0) else bySex(11.7, 9.3)
        val ironWoman = if (years < MENOPAUSE_AGE) 16.0 else 11.0
        val references =
            listOf(
                target(Nutrient.FIBER, 25.0),
                limit(Nutrient.SUGARS, EU_TOTAL_SUGARS_G),
                limit(Nutrient.SATURATED_FAT, kcal * WHO_SATURATED_SHARE / KCAL_PER_G_FAT),
                target(Nutrient.ALA, kcal * ALA_ENERGY_SHARE / KCAL_PER_G_FAT),
                limit(Nutrient.SODIUM, 2000.0),
                target(Nutrient.POTASSIUM, 3500.0),
                target(Nutrient.CALCIUM, if (years <= YOUNG_ADULT_UNTIL) 1000.0 else 950.0, UpperLimit(2500.0)),
                target(Nutrient.IRON, bySex(11.0, ironWoman)),
                target(Nutrient.MAGNESIUM, bySex(350.0, 300.0), UpperLimit(250.0, supplementsOnly = true)),
                target(Nutrient.PHOSPHORUS, 550.0),
                target(Nutrient.ZINC, zinc, UpperLimit(25.0)),
                target(Nutrient.COPPER, bySex(1.6, 1.3), UpperLimit(weightKg?.let { it * COPPER_ADI_MG_PER_KG } ?: COPPER_UL_MG)),
                target(Nutrient.MANGANESE, 3.0),
                target(Nutrient.SELENIUM, 70.0, UpperLimit(255.0)),
                target(Nutrient.VITAMIN_C, bySex(110.0, 95.0)),
                target(Nutrient.VITAMIN_D, 15.0, UpperLimit(100.0)),
                target(Nutrient.VITAMIN_E, bySex(13.0, 11.0), UpperLimit(300.0)),
                target(Nutrient.VITAMIN_K, 70.0),
                target(Nutrient.THIAMIN, kcal * MJ_PER_KCAL * THIAMIN_MG_PER_MJ),
                target(Nutrient.RIBOFLAVIN, 1.6),
                target(Nutrient.PANTOTHENIC_ACID, 5.0),
                target(Nutrient.VITAMIN_B6, bySex(1.7, 1.6), UpperLimit(12.0)),
                target(Nutrient.FOLATE, 330.0, UpperLimit(1000.0, supplementsOnly = true)),
                target(Nutrient.VITAMIN_B12, 4.0),
                target(Nutrient.CHOLINE, 400.0),
                limit(Nutrient.CAFFEINE, 400.0),
            )
        return references.filter { it.amount > 0.0 }.associateBy { it.nutrient }
    }

    private fun target(
        nutrient: Nutrient,
        amount: Double,
        upperLimit: UpperLimit? = null,
    ) = NutrientReference(nutrient, ReferenceKind.TARGET, amount, upperLimit)

    private fun limit(
        nutrient: Nutrient,
        amount: Double,
    ) = NutrientReference(nutrient, ReferenceKind.LIMIT, amount)
}
