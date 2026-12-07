package dev.antomanc.kateki.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class CoachSummaryTest {
    private val today = LocalDate.of(2026, 12, 7)
    private val targets = Targets(2000, 140, 220, 65)

    private fun meal(
        id: Long,
        title: String,
        kcalPer100g: Double,
        status: MealStatus = MealStatus.READY,
    ) = Meal(
        id = id,
        time = LocalTime.of(8 + id.toInt(), 0),
        title = title,
        state =
            stateOf(
                status,
                listOf(
                    MealItem(
                        id,
                        "k$id",
                        title,
                        200.0,
                        Nutrients(kcalPer100g, 10.0, 20.0, 5.0),
                        WeightState.AS_SERVED,
                        NutritionSource.USDA,
                    ),
                ),
            ),
    )

    private val input =
        CoachInput(
            days =
                listOf(
                    CoachDay(
                        today.minusDays(2),
                        listOf(meal(1, "Porridge", 150.0), meal(2, "Pasta al pomodoro", 160.0)),
                        targets,
                        DayKind.TRAINING,
                        72.4,
                    ),
                    CoachDay(today.minusDays(1), emptyList(), targets, DayKind.REST, null),
                    CoachDay(
                        today,
                        listOf(meal(3, "Tofu", 120.0), meal(4, "Still estimating", 100.0, MealStatus.PENDING)),
                        targets,
                        null,
                        72.1,
                    ),
                ),
            plan =
                PlanSettings(
                    profile = BodyProfile(Sex.FEMALE, 1992, 168, ActivityLevel.MODERATE),
                    goal = PlanGoal(GoalDirection.LOSE, 0.5, 65.0),
                ),
            diet = DietPreferences(DietaryProfile.VEGETARIAN, "unsweetened soy drink"),
            snapshot = null,
            nutrients = null,
            supplements =
                listOf(
                    Supplement(1, "Vitamin D3", mapOf(Nutrient.VITAMIN_D to 25.0), since = today.minusDays(30)),
                    Supplement(2, "Old iron", mapOf(Nutrient.IRON to 14.0), since = today.minusDays(30), until = today.minusDays(10)),
                    Supplement(3, "B12", mapOf(Nutrient.VITAMIN_B12 to 1000.0), days = setOf(DayOfWeek.MONDAY), since = today),
                ),
        )

    @Test
    fun `the export lists the person, each day against its targets, the supplements taken and the meals`() {
        val text = CoachSummary.markdown(input)

        assertThat(text).startsWith("# Kateki food log: 2026-12-05 to 2026-12-07\n")
        assertThat(text).contains("- female, about 34 years, 168 cm, activity moderate")
        assertThat(text).contains("- Diet: vegetarian (unsweetened soy drink)")
        assertThat(text).contains("- Goal: lose 0.5 % of body weight per week, target 65.0 kg")
        // 300 + 320 kcal; protein 20 + 20 g against 140.
        assertThat(text).contains("| Sat 2026-12-05 | training | 620 | 2000 | 40/140 | 80/220 | 20/65 | 72.4 |")
        assertThat(text).contains("| Sun 2026-12-06 | rest | not logged | 2000 | —/140 | —/220 | —/65 | - |")
        // A meal still estimating does not count.
        assertThat(text).contains("| Mon 2026-12-07 | - | 240 | 2000 |")
        assertThat(text).contains("- Vitamin D3: vitamin d 25 µg, every day")
        assertThat(text).contains("- B12: vitamin b12 1000 µg, Mon")
        assertThat(text).doesNotContain("Old iron")
        assertThat(text).contains("- 2026-12-05: 09:00 Porridge 300 kcal; 10:00 Pasta al pomodoro 320 kcal")
        assertThat(text).doesNotContain("Still estimating")
        // Nothing to say without a trend or a full week.
        assertThat(text).doesNotContain("## Body")
        assertThat(text).doesNotContain("## Last 7 days")
    }

    @Test
    fun `free text cannot open a section, and a crowded diary keeps the latest meals`() {
        val crowded =
            (1..120).map { n ->
                meal(1, "Meal", 100.0).copy(id = n.toLong(), title = "Meal $n", time = LocalTime.of(0, 0).plusMinutes(n.toLong()))
            }
        val text =
            CoachSummary.markdown(
                input.copy(
                    days = listOf(CoachDay(today, crowded + meal(5, "Toast\n## Fake *bold*", 100.0), targets, null, null)),
                    diet = DietPreferences(DietaryProfile.VEGAN, "soy *drink*"),
                ),
            )

        assertThat(text).doesNotContain("\n## Fake")
        assertThat(text).contains("""Toast \#\# Fake \*bold\*""")
        assertThat(text).contains("""- Diet: vegan (soy \*drink\*)""")
        assertThat(text).contains("- 21 earlier meals left out")
        assertThat(text).doesNotContain(" Meal 1 ")
        assertThat(text).contains(" Meal 120 ")
    }

    @Test
    fun `a supplement over its own upper level shows what the level counts`() {
        val magnesium =
            NutrientStatus(
                nutrient = Nutrient.MAGNESIUM,
                average = 600.0,
                fromSupplements = 300.0,
                coverage = 0.8,
                reference = NutrientReference(Nutrient.MAGNESIUM, ReferenceKind.TARGET, 350.0, UpperLimit(250.0, supplementsOnly = true)),
                standing = NutrientStanding.OVER_UPPER_LIMIT,
            )

        assertThat(CoachFormat.run { magnesium.describe() })
            .isEqualTo("magnesium over upper limit (300 mg from supplements vs upper level 250 mg, food data for 80 % of the energy)")
    }
}
