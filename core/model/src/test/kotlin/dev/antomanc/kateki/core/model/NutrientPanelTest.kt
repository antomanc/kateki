package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class NutrientPanelTest {
    private val monday = LocalDate.of(2026, 11, 30)
    private val woman = BodyProfile(sex = Sex.FEMALE, birthYear = 1990)

    private fun meal(
        kcal: Double,
        micros: Map<Nutrient, Double>,
        status: MealStatus = MealStatus.READY,
    ) = Meal(
        id = 1,
        time = LocalTime.NOON,
        title = "meal",
        state =
            stateOf(
                status,
                listOf(
                    MealItem(
                        id = 1,
                        foodKey = "f",
                        name = "food",
                        grams = 100.0,
                        per100g = Nutrients(kcal, 0.0, 0.0, 0.0),
                        weightState = WeightState.AS_SERVED,
                        source = NutritionSource.USDA,
                        micronutrientsPer100g = Micronutrients(micros),
                    ),
                ),
            ),
    )

    private fun week(
        count: Int,
        vararg meals: Meal,
    ) = (0 until count).associate { monday.plusDays(it.toLong()) to meals.toList() }

    private fun report(
        days: Map<LocalDate, List<Meal>>,
        supplements: List<Supplement> = emptyList(),
        profile: BodyProfile = woman,
        diet: DietaryProfile = DietaryProfile.OMNIVORE,
        weightKg: Double? = null,
    ) = NutrientPanel.report(days, supplements, profile, diet, today = monday.plusDays(6), weightKg = weightKg)

    private fun NutrientReport.of(nutrient: Nutrient) = statuses.single { it.nutrient == nutrient }

    @Test
    fun `fewer than three complete days say how many are missing and nothing else`() {
        val report = report(week(2, meal(2000.0, mapOf(Nutrient.IRON to 5.0))))

        assertThat(report.daysMissing).isEqualTo(1)
        assertThat(report.statuses).isEmpty()
    }

    @Test
    fun `averages are per day and rated against the person's references`() {
        val report = report(week(4, meal(2000.0, mapOf(Nutrient.IRON to 8.0, Nutrient.FIBER to 30.0))))

        val iron = report.of(Nutrient.IRON)
        assertThat(iron.average!!).isWithin(1e-9).of(8.0)
        // A woman under 50 needs 16 mg: half of it is low.
        assertThat(iron.standing).isEqualTo(NutrientStanding.LOW)
        assertThat(iron.ratio!!).isWithin(1e-9).of(0.5)
        assertThat(report.of(Nutrient.FIBER).standing).isEqualTo(NutrientStanding.ENOUGH)
        assertThat(report.daysMissing).isEqualTo(0)
    }

    @Test
    fun `a nutrient most of the energy does not report stays unknown, not low`() {
        val known = meal(500.0, mapOf(Nutrient.CALCIUM to 200.0))
        val estimate = meal(1500.0, emptyMap())

        val calcium = report(week(3, known, estimate)).of(Nutrient.CALCIUM)

        assertThat(calcium.standing).isEqualTo(NutrientStanding.UNKNOWN)
        assertThat(calcium.average).isNull()
        assertThat(calcium.coverage).isWithin(1e-9).of(0.25)
    }

    @Test
    fun `meals not ready do not count`() {
        val ready = meal(2000.0, mapOf(Nutrient.SODIUM to 1500.0))
        val failed = meal(2000.0, mapOf(Nutrient.SODIUM to 5000.0), status = MealStatus.ERROR)

        assertThat(report(week(3, ready, failed)).of(Nutrient.SODIUM).average!!).isWithin(1e-9).of(1500.0)
    }

    @Test
    fun `limits are crossed upward, and the watch list puts them before what is low`() {
        val salty = meal(2000.0, mapOf(Nutrient.SODIUM to 3000.0, Nutrient.IRON to 4.0, Nutrient.CALCIUM to 600.0))

        val report = report(week(3, salty))

        assertThat(report.of(Nutrient.SODIUM).standing).isEqualTo(NutrientStanding.OVER_LIMIT)
        assertThat(report.watch.map { it.nutrient })
            .containsExactly(Nutrient.SODIUM, Nutrient.IRON, Nutrient.CALCIUM)
            .inOrder()
    }

    @Test
    fun `the watch list keeps the five most pressing`() {
        val poor =
            meal(
                2000.0,
                mapOf(
                    Nutrient.FIBER to 1.0,
                    Nutrient.IRON to 2.0,
                    Nutrient.CALCIUM to 100.0,
                    Nutrient.MAGNESIUM to 50.0,
                    Nutrient.POTASSIUM to 500.0,
                    Nutrient.ZINC to 1.0,
                    Nutrient.VITAMIN_C to 60.0,
                ),
            )

        val watch = report(week(3, poor)).watch

        assertThat(watch).hasSize(NutrientPanel.WATCH_LIMIT)
        assertThat(watch.map { it.nutrient }).doesNotContain(Nutrient.VITAMIN_C)
        assertThat(watch.first().nutrient).isEqualTo(Nutrient.FIBER)
    }

    @Test
    fun `supplements add their doses on the days they are taken, from the day they were added`() {
        val food = meal(2000.0, mapOf(Nutrient.VITAMIN_D to 2.0))
        val weekly = Supplement(1, "D3", mapOf(Nutrient.VITAMIN_D to 50.0), days = setOf(DayOfWeek.MONDAY), since = monday)
        val late = Supplement(2, "B12", mapOf(Nutrient.VITAMIN_B12 to 25.0), since = monday.plusDays(2))

        val report = report(week(4, food), listOf(weekly, late))

        val d = report.of(Nutrient.VITAMIN_D)
        assertThat(d.average!!).isWithin(1e-9).of(2.0 + 50.0 / 4)
        assertThat(d.fromSupplements).isWithin(1e-9).of(12.5)
        // No food reports B12, yet the supplement makes it known: two of four days at 25 µg.
        val b12 = report.of(Nutrient.VITAMIN_B12)
        assertThat(b12.average!!).isWithin(1e-9).of(12.5)
        assertThat(b12.standing).isEqualTo(NutrientStanding.ENOUGH)
    }

    @Test
    fun `an upper level for supplements only counts the supplement`() {
        val food = meal(2000.0, mapOf(Nutrient.MAGNESIUM to 400.0))
        val pill = Supplement(1, "Mg", mapOf(Nutrient.MAGNESIUM to 300.0), since = monday)

        val magnesium = report(week(3, food), listOf(pill)).of(Nutrient.MAGNESIUM)

        assertThat(magnesium.standing).isEqualTo(NutrientStanding.OVER_UPPER_LIMIT)
        assertThat(magnesium.ratio!!).isWithin(1e-9).of(300.0 / 250.0)
        assertThat(report(week(3, food)).of(Nutrient.MAGNESIUM).standing).isEqualTo(NutrientStanding.ENOUGH)
    }

    @Test
    fun `nutrients without a reference are shown as plain amounts`() {
        val fish = meal(2000.0, mapOf(Nutrient.EPA to 0.5))

        assertThat(report(week(3, fish)).of(Nutrient.EPA).standing).isEqualTo(NutrientStanding.UNRATED)
    }

    @Test
    fun `a stopped supplement counts only up to its last day`() {
        val food = meal(2000.0, emptyMap())
        val stopped = Supplement(1, "B12", mapOf(Nutrient.VITAMIN_B12 to 40.0), since = monday, until = monday.plusDays(1))

        val b12 = report(week(4, food), listOf(stopped)).of(Nutrient.VITAMIN_B12)

        assertThat(b12.average!!).isWithin(1e-9).of(20.0)
    }

    @Test
    fun `folic acid counts as 1,7 times its weight in folate, and against the upper level as it is`() {
        val food = meal(2000.0, mapOf(Nutrient.FOLATE to 100.0))
        val pill = Supplement(1, "Folic acid", mapOf(Nutrient.FOLATE to 200.0), since = monday)

        val folate = report(week(3, food), listOf(pill)).of(Nutrient.FOLATE)

        assertThat(folate.average!!).isWithin(1e-9).of(100.0 + 340.0)
        assertThat(folate.fromSupplements).isWithin(1e-9).of(200.0)
        assertThat(folate.standing).isEqualTo(NutrientStanding.ENOUGH)
    }

    @Test
    fun `copper's safe intake follows the body weight`() {
        val liver = meal(2000.0, mapOf(Nutrient.COPPER to 4.0))

        assertThat(report(week(3, liver), weightKg = 50.0).of(Nutrient.COPPER).standing).isEqualTo(NutrientStanding.OVER_UPPER_LIMIT)
        assertThat(report(week(3, liver), weightKg = 80.0).of(Nutrient.COPPER).standing).isEqualTo(NutrientStanding.ENOUGH)
    }

    @Test
    fun `vitamin A has no reference, since the tables and EFSA count carotenes differently`() {
        val carrots = meal(2000.0, mapOf(Nutrient.VITAMIN_A to 300.0))

        assertThat(report(week(3, carrots)).of(Nutrient.VITAMIN_A).standing).isEqualTo(NutrientStanding.UNRATED)
    }
}
