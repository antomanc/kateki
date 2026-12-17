package dev.antomanc.kateki.appfunctions

import androidx.appfunctions.AppFunctionDisabledException
import androidx.appfunctions.AppFunctionInvalidArgumentException
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.plan.InMemoryPlanRepository
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.EstimationErrorReason
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Phase
import dev.antomanc.kateki.core.model.PhaseKind
import dev.antomanc.kateki.core.model.PhaseStrategy
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.estimation.MealEstimator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class KatekiAppFunctionsTest {
    private val zone = ZoneId.of("Europe/Rome")
    private val clock = Clock.fixed(Instant.parse("2026-12-10T11:30:00Z"), zone) // 12:30 local
    private val today = LocalDate.of(2026, 12, 10)
    private val targets = Targets(kcal = 2200, protein = 150, carbs = 240, fat = 70)

    private fun item(
        id: Long,
        name: String,
        grams: Double,
        kcalPer100: Double,
        p: Double,
        c: Double,
        f: Double,
    ) = MealItem(
        id = id,
        foodKey = name.lowercase(),
        name = name,
        grams = grams,
        per100g = Nutrients(kcalPer100, p, c, f),
        weightState = WeightState.AS_SERVED,
        source = NutritionSource.USDA,
    )

    private fun settingsRepo(enabled: Boolean = true) =
        InMemorySettingsRepository(
            UserSettings(
                theme = ThemePreference.SYSTEM,
                diet = DietPreferences(DietaryProfile.OMNIVORE),
                appFunctions = enabled,
            ),
        )

    private fun stubEngine(handler: suspend (MealInput) -> MealEstimate) =
        object : MealEstimationEngine {
            override suspend fun estimate(
                input: MealInput,
                diet: DietPreferences,
            ): MealEstimate = handler(input)

            override suspend fun refine(
                meal: Meal,
                instruction: String,
                diet: DietPreferences,
            ): MealEstimate = error("unused")
        }

    @Test
    fun `all functions fail with AppFunctionDisabledException when opted out`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val diary = InMemoryDiaryRepository()
            val plan = InMemoryPlanRepository(listOf(PlanBudget(PlanBudget.SINCE_ALWAYS, targets, origin = BudgetOrigin.MANUAL)))
            val settings = settingsRepo(enabled = false)
            val estimator = MealEstimator(diary, settings, stubEngine { error("should not run") }) {}
            val functions = KatekiAppFunctions(diary, plan, settings, estimator, SequentialIds(), clock, backgroundScope, dispatcher)

            for (call in listOf<suspend () -> Unit>(
                { functions.getRemainingMacros() },
                { functions.getTodaySummary() },
                { functions.quickLogMeal("200g Greek yogurt") },
            )) {
                var thrown: Throwable? = null
                try {
                    call()
                } catch (e: AppFunctionDisabledException) {
                    thrown = e
                }
                assertThat(thrown).isInstanceOf(AppFunctionDisabledException::class.java)
            }
        }

    @Test
    fun `getRemainingMacros subtracts only ready meals, counts pending and queued, and reports day kind`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val diary = InMemoryDiaryRepository()
            diary.upsert(
                today,
                Meal(
                    id = 1,
                    time = LocalTime.of(8, 15),
                    title = "Oatmeal",
                    state = MealState.Ready(listOf(item(10, "Oats", 100.0, 500.0, 20.0, 70.0, 10.0))),
                ),
            )
            diary.upsert(
                today,
                Meal(id = 2, time = LocalTime.of(10, 0), title = "Snack", state = MealState.Queued(MealInput("apple"))),
            )
            diary.upsert(
                today,
                Meal(
                    id = 3,
                    time = LocalTime.of(11, 0),
                    title = "Failed",
                    state = MealState.Failed(MealInput("???"), EstimationErrorReason.UNREADABLE),
                ),
            )
            val plan =
                InMemoryPlanRepository(
                    listOf(
                        PlanBudget(
                            effectiveFrom = PlanBudget.SINCE_ALWAYS,
                            average = targets,
                            training = TrainingSplit(enabled = true, days = setOf(DayOfWeek.THURSDAY), bonusPct = 0),
                            origin = BudgetOrigin.MANUAL,
                        ),
                    ),
                )
            val settings = settingsRepo(enabled = true)
            val estimator = MealEstimator(diary, settings, stubEngine { error("unused") }) {}
            val functions = KatekiAppFunctions(diary, plan, settings, estimator, SequentialIds(), clock, backgroundScope, dispatcher)

            val result = functions.getRemainingMacros()

            assertThat(result.date).isEqualTo("2026-12-10")
            assertThat(result.consumed).isEqualTo(MacroTotals(500, 20, 70, 10))
            assertThat(result.target).isEqualTo(MacroTotals(2200, 150, 240, 70))
            assertThat(result.remaining).isEqualTo(MacroTotals(1700, 130, 170, 60))
            assertThat(result.dayKind).isEqualTo("training")
            assertThat(result.pendingMealCount).isEqualTo(1)
        }

    @Test
    fun `getRemainingMacros returns negative values when intake exceeds target`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val diary = InMemoryDiaryRepository()
            diary.upsert(
                today,
                Meal(
                    id = 1,
                    time = LocalTime.of(13, 0),
                    title = "Feast",
                    state = MealState.Ready(listOf(item(10, "Pizza", 100.0, 2500.0, 160.0, 260.0, 80.0))),
                ),
            )
            val plan = InMemoryPlanRepository(listOf(PlanBudget(PlanBudget.SINCE_ALWAYS, targets, origin = BudgetOrigin.MANUAL)))
            val settings = settingsRepo(enabled = true)
            val estimator = MealEstimator(diary, settings, stubEngine { error("unused") }) {}
            val functions = KatekiAppFunctions(diary, plan, settings, estimator, SequentialIds(), clock, backgroundScope, dispatcher)

            val result = functions.getRemainingMacros()

            assertThat(result.remaining).isEqualTo(MacroTotals(-300, -10, -20, -10))
        }

    @Test
    fun `getTodaySummary returns active phase, day kind, and chronological meals`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val diary = InMemoryDiaryRepository()
            diary.upsert(
                today,
                Meal(
                    id = 1,
                    time = LocalTime.of(8, 0),
                    title = "Yogurt",
                    state = MealState.Ready(listOf(item(10, "Yogurt", 200.0, 60.0, 10.0, 4.0, 0.5))),
                ),
            )
            diary.upsert(
                today,
                Meal(id = 2, time = LocalTime.of(12, 15), title = "Chicken bowl", state = MealState.Pending(MealInput("chicken bowl"))),
            )
            val phase =
                Phase(
                    id = "phase-1",
                    kind = PhaseKind.CUT,
                    strategy = PhaseStrategy.INVERSE_CUT,
                    startDate = today.minusWeeks(2),
                    startWeightKg = 78.0,
                )
            val plan =
                InMemoryPlanRepository(
                    budgets =
                        listOf(
                            PlanBudget(
                                effectiveFrom = PlanBudget.SINCE_ALWAYS,
                                average = targets,
                                training = TrainingSplit(enabled = true, days = setOf(DayOfWeek.MONDAY), bonusPct = 0),
                                origin = BudgetOrigin.CHECK_IN,
                            ),
                        ),
                    phases = listOf(phase),
                )
            plan.setDayKind(today, DayKind.REST)
            val settings = settingsRepo(enabled = true)
            val estimator = MealEstimator(diary, settings, stubEngine { error("unused") }) {}
            val functions = KatekiAppFunctions(diary, plan, settings, estimator, SequentialIds(), clock, backgroundScope, dispatcher)

            val summary = functions.getTodaySummary()

            assertThat(summary.date).isEqualTo("2026-12-10")
            assertThat(summary.activePhase).isEqualTo("inverse_cut")
            assertThat(summary.dayKind).isEqualTo("rest")
            assertThat(summary.consumed).isEqualTo(MacroTotals(120, 20, 8, 1))
            assertThat(summary.remaining).isEqualTo(MacroTotals(2080, 130, 232, 69))
            assertThat(summary.meals)
                .containsExactly(
                    LoggedMealSummary(1, "08:00", "Yogurt", "ready", MacroTotals(120, 20, 8, 1)),
                    LoggedMealSummary(2, "12:15", "Chicken bowl", "pending", MacroTotals(0, 0, 0, 0)),
                ).inOrder()
        }

    @Test
    fun `quickLogMeal rejects blank descriptions`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val diary = InMemoryDiaryRepository()
            val plan = InMemoryPlanRepository(listOf(PlanBudget(PlanBudget.SINCE_ALWAYS, targets, origin = BudgetOrigin.MANUAL)))
            val settings = settingsRepo(enabled = true)
            val estimator = MealEstimator(diary, settings, stubEngine { error("unused") }) {}
            val functions = KatekiAppFunctions(diary, plan, settings, estimator, SequentialIds(), clock, backgroundScope, dispatcher)

            var thrown: Throwable? = null
            try {
                functions.quickLogMeal("   \n ")
            } catch (e: AppFunctionInvalidArgumentException) {
                thrown = e
            }
            assertThat(thrown).isInstanceOf(AppFunctionInvalidArgumentException::class.java)
            assertThat(diary.meals(today).first()).isEmpty()
        }

    @Test
    fun `quickLogMeal estimates, saves to today's diary, and returns updated remaining kcal`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val diary = InMemoryDiaryRepository()
            val plan = InMemoryPlanRepository(listOf(PlanBudget(PlanBudget.SINCE_ALWAYS, targets, origin = BudgetOrigin.MANUAL)))
            val settings = settingsRepo(enabled = true)
            val estimator =
                MealEstimator(
                    diary,
                    settings,
                    stubEngine {
                        MealEstimate(
                            title = "Chicken salad",
                            items = listOf(item(99, "Chicken salad", 300.0, 150.0, 14.0, 5.0, 8.0)),
                        )
                    },
                ) {}
            val functions =
                KatekiAppFunctions(diary, plan, settings, estimator, SequentialIds(start = 50), clock, backgroundScope, dispatcher)

            val result = functions.quickLogMeal("  chicken salad with olive oil ")

            assertThat(result).isEqualTo(
                QuickLogMealResult(
                    mealId = 50,
                    date = "2026-12-10",
                    time = "12:30",
                    title = "Chicken salad",
                    status = "review",
                    macros = null,
                    remainingKcal = 2200,
                    message = null,
                ),
            )
            val saved = diary.meals(today).first().single()
            assertThat(saved.status).isEqualTo(MealStatus.REVIEW)
            val proposal = (saved.state as MealState.Review).proposal
            assertThat(saved.copy(state = proposal).totalKcalRounded).isEqualTo(450)
            assertThat(saved.title).isEqualTo("Chicken salad")
        }

    @Test
    fun `quickLogMeal reports queued status when offline and error status when AI is unconfigured`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val diary = InMemoryDiaryRepository()
            val plan = InMemoryPlanRepository(listOf(PlanBudget(PlanBudget.SINCE_ALWAYS, targets, origin = BudgetOrigin.MANUAL)))
            val settings = settingsRepo(enabled = true)
            var scheduled = 0
            val offlineEstimator =
                MealEstimator(
                    diary,
                    settings,
                    stubEngine { throw EstimationException("offline", EstimationErrorReason.OFFLINE) },
                ) { scheduled++ }
            val offlineFunctions =
                KatekiAppFunctions(diary, plan, settings, offlineEstimator, SequentialIds(start = 1), clock, backgroundScope, dispatcher)

            val queued = offlineFunctions.quickLogMeal("banana")
            assertThat(queued.status).isEqualTo("queued")
            assertThat(queued.macros).isNull()
            assertThat(queued.message).contains("queued")
            assertThat(scheduled).isEqualTo(1)

            val unconfiguredEstimator =
                MealEstimator(
                    diary,
                    settings,
                    stubEngine { throw EstimationException("no key", EstimationErrorReason.NOT_CONFIGURED) },
                ) {}
            val errorFunctions =
                KatekiAppFunctions(
                    diary,
                    plan,
                    settings,
                    unconfiguredEstimator,
                    SequentialIds(start = 2),
                    clock,
                    backgroundScope,
                    dispatcher,
                )

            val failed = errorFunctions.quickLogMeal("toast")
            assertThat(failed.status).isEqualTo("error")
            assertThat(failed.macros).isNull()
            assertThat(failed.message).contains("Settings")
        }

    @Test
    fun `cancelling quickLogMeal mid-flight still finishes estimation on app scope`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val diary = InMemoryDiaryRepository()
            val plan = InMemoryPlanRepository(listOf(PlanBudget(PlanBudget.SINCE_ALWAYS, targets, origin = BudgetOrigin.MANUAL)))
            val settings = settingsRepo(enabled = true)
            val gate = CompletableDeferred<Unit>()
            val estimator =
                MealEstimator(
                    diary,
                    settings,
                    stubEngine {
                        gate.await()
                        MealEstimate("Espresso & croissant", listOf(item(10, "Croissant", 100.0, 400.0, 8.0, 45.0, 21.0)))
                    },
                ) {}
            val appScope = CoroutineScope(SupervisorJob() + dispatcher)
            try {
                val functions =
                    KatekiAppFunctions(diary, plan, settings, estimator, SequentialIds(start = 7), clock, appScope, dispatcher)

                val call = async { functions.quickLogMeal("espresso and croissant") }
                runCurrent()
                call.cancelAndJoin()
                gate.complete(Unit)
                advanceUntilIdle()

                val saved = diary.meals(today).first().single()
                assertThat(saved.status).isEqualTo(MealStatus.REVIEW)
                assertThat(saved.title).isEqualTo("Espresso & croissant")
                assertThrows(Throwable::class.java) { call.getCompleted() }
            } finally {
                appScope.cancel()
            }
        }
}
