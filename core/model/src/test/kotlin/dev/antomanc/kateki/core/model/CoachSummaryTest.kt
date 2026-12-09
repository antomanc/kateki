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

    private val activeCut =
        PhaseSetup(PhaseStrategy.INVERSE_CUT, startWeightKg = 76.0, targetWeightKg = 66.0)
            .toPhase("cut", today.minusWeeks(5))
            .copy(dietBreaks = listOf(DietBreak(today.minusDays(3), 14, preBreakKcal = 1700)))
    private val pastBulk =
        Phase(
            id = "bulk",
            kind = PhaseKind.BULK,
            strategy = PhaseStrategy.LEAN_BULK,
            startDate = LocalDate.of(2026, 3, 2),
            endDate = LocalDate.of(2026, 6, 22),
            startWeightKg = 70.0,
            endWeightKg = 73.2,
            startRatePct = 0.25,
            endRatePct = 0.25,
            avgAdherencePct = 94,
            closeReason = PhaseCloseReason.TARGET_REACHED,
        )
    private val checkIn =
        WeeklyCheckInLog(
            id = "l1",
            date = today.minusDays(7),
            phaseId = "cut",
            trendWeightKg = 72.6,
            estimatedTdeeKcal = 2250,
            previousKcal = 1750,
            proposedKcal = 1700,
            appliedKcal = 1700,
            appliedProteinG = 158,
            appliedCarbsG = 150,
            appliedFatG = 52,
            decision = CheckInDecision.APPLIED,
            biofeedback = Biofeedback(energy = SignalLevel.LOW, sleep = SignalLevel.GOOD),
        )
    private val lowFat =
        Guardrail(
            GuardrailKind.LOW_FAT,
            GuardrailLevel.ADVISORY,
            GuardrailAction.RAISE_FAT,
            GuardrailMetrics(0.6, 0.65, GuardrailUnit.G_PER_KG),
            "Whittaker & Wu 2021",
        )

    @Test
    fun `an active phase, its guardrails, recent check-ins and past phases join the export`() {
        val text =
            CoachSummary.markdown(
                input.copy(
                    plan =
                        input.plan.copy(
                            profile = input.plan.profile.copy(experience = TrainingExperience.INTERMEDIATE, bodyFatPct = 27.0),
                        ),
                    activePhase = activeCut,
                    pastPhases = listOf(pastBulk, activeCut),
                    checkInLogs = listOf(checkIn),
                    guardrails = GuardrailReport(listOf(lowFat), 4, 5, allClear = false),
                ),
            )

        assertThat(
            text,
        ).contains("- female, about 34 years, 168 cm, activity moderate, training experience intermediate, body fat about 27.0 %")
        assertThat(text).contains("- Phase: cut (inverse cut) since 2026-11-02, week 5, 0 % done")
        assertThat(text).contains("- Current rate 0.90 % of body weight per week (tapering 0.90 → 0.35), target 66.0 kg")
        assertThat(text).contains("- On a diet break: day 4 of 14, at expenditure (cut average was 1700 kcal)")
        assertThat(text).contains("- Effective cut weeks 4.6, 0.0 since the last break, 1 diet breaks so far")
        assertThat(text).contains("## Guardrails\n- advisory: low fat, 0.6 against 0.65 g/kg, suggests raise fat (Whittaker & Wu 2021)")
        assertThat(text).contains(
            "## Weekly check-ins & biofeedback\n- 2026-11-30: applied, 1750 → 1700 kcal (P 158 / C 150 / F 52 g), trend 72.6 kg, " +
                "expenditure 2250 kcal; energy low, sleep good",
        )
        assertThat(text).contains(
            "## Past phases\n- lean bulk 2026-03-02 to 2026-06-22: 16.0 weeks, 70.0 → 73.2 kg, " +
                "0 diet breaks, adherence 94 %, target reached",
        )
        assertThat(CoachSummary.markdown(input)).doesNotContain("## Guardrails")
        assertThat(CoachSummary.markdown(input)).doesNotContain("## Past phases")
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
