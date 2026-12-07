package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NutrientReferencesTest {
    private fun refs(
        sex: Sex?,
        age: Int? = 35,
        diet: DietaryProfile = DietaryProfile.OMNIVORE,
        kcal: Double = 2000.0,
    ) = NutrientReferences.forPerson(sex, age, diet, kcal)

    @Test
    fun `values follow sex and age`() {
        assertThat(refs(Sex.FEMALE)[Nutrient.IRON]!!.amount).isEqualTo(16.0)
        assertThat(refs(Sex.FEMALE, age = 55)[Nutrient.IRON]!!.amount).isEqualTo(11.0)
        assertThat(refs(Sex.MALE)[Nutrient.IRON]!!.amount).isEqualTo(11.0)
        assertThat(refs(Sex.MALE, age = 20)[Nutrient.CALCIUM]!!.amount).isEqualTo(1000.0)
        assertThat(refs(Sex.MALE)[Nutrient.CALCIUM]!!.amount).isEqualTo(950.0)
    }

    @Test
    fun `without a sex the higher value applies`() {
        assertThat(refs(null)[Nutrient.IRON]!!.amount).isEqualTo(16.0)
        assertThat(refs(null)[Nutrient.VITAMIN_C]!!.amount).isEqualTo(110.0)
    }

    @Test
    fun `plant-based diets need more zinc`() {
        assertThat(refs(Sex.MALE, diet = DietaryProfile.VEGAN)[Nutrient.ZINC]!!.amount).isEqualTo(14.0)
        assertThat(refs(Sex.MALE)[Nutrient.ZINC]!!.amount).isEqualTo(11.7)
    }

    @Test
    fun `shares of energy scale with what is eaten`() {
        val saturated = refs(Sex.MALE, kcal = 2700.0)[Nutrient.SATURATED_FAT]!!

        assertThat(saturated.kind).isEqualTo(ReferenceKind.LIMIT)
        assertThat(saturated.amount).isWithin(1e-9).of(30.0)
    }

    @Test
    fun `limits and upper levels`() {
        val refs = refs(Sex.FEMALE)

        assertThat(refs[Nutrient.SODIUM]!!.kind).isEqualTo(ReferenceKind.LIMIT)
        assertThat(refs[Nutrient.CAFFEINE]!!.amount).isEqualTo(400.0)
        assertThat(refs[Nutrient.VITAMIN_D]!!.upperLimit).isEqualTo(UpperLimit(100.0))
        assertThat(refs[Nutrient.FOLATE]!!.upperLimit!!.supplementsOnly).isTrue()
        assertThat(refs[Nutrient.NIACIN]).isNull()
        assertThat(refs[Nutrient.ALCOHOL]).isNull()
    }
}
