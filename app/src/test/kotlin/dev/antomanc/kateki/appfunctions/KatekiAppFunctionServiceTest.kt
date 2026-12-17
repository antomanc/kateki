package dev.antomanc.kateki.appfunctions

import android.content.Context
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.AppFunctionDisabledException
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionName
import androidx.appfunctions.AppFunctionSearchSpec
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.testing.AppFunctionTestRule
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.plan.InMemoryPlanRepository
import dev.antomanc.kateki.core.model.BudgetOrigin
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealEstimate
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.estimation.MealEstimator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KatekiAppFunctionServiceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @get:Rule
    val appFunctionTestRule = AppFunctionTestRule(context)

    private val appFunctionManager by lazy { appFunctionTestRule.getAppFunctionManager() }
    private val today = LocalDate.of(2026, 12, 10)
    private val clock = Clock.fixed(Instant.parse("2026-12-10T11:30:00Z"), ZoneId.of("Europe/Rome"))
    private val targets = Targets(kcal = 2000, protein = 140, carbs = 220, fat = 65)
    private lateinit var diary: InMemoryDiaryRepository
    private lateinit var settings: InMemorySettingsRepository
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        diary = InMemoryDiaryRepository()
        settings =
            InMemorySettingsRepository(
                UserSettings(
                    theme = ThemePreference.SYSTEM,
                    diet = DietPreferences(DietaryProfile.OMNIVORE),
                    appFunctions = true,
                ),
            )
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val plan = InMemoryPlanRepository(listOf(PlanBudget(PlanBudget.SINCE_ALWAYS, targets, origin = BudgetOrigin.MANUAL)))
        val engine =
            object : MealEstimationEngine {
                override suspend fun estimate(
                    input: MealInput,
                    diet: DietPreferences,
                ): MealEstimate {
                    val item =
                        MealItem(
                            id = 99,
                            foodKey = "yogurt",
                            name = "Greek yogurt",
                            grams = 200.0,
                            per100g = Nutrients(95.0, 10.0, 4.0, 4.0),
                            weightState = WeightState.AS_SERVED,
                            source = NutritionSource.USDA,
                        )
                    return MealEstimate("Greek yogurt", listOf(item))
                }

                override suspend fun refine(
                    meal: Meal,
                    instruction: String,
                    diet: DietPreferences,
                ) = error("unused")
            }
        val estimator = MealEstimator(diary, settings, engine) {}
        BaseKatekiAppFunctionService.overrideFunctions =
            KatekiAppFunctions(diary, plan, settings, estimator, SequentialIds(start = 10), clock, scope, Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        BaseKatekiAppFunctionService.overrideFunctions = null
        scope.cancel()
    }

    @Test
    fun `discovers all three functions disabled by default and toggles them with AppFunctionsSync`(): Unit =
        runBlocking {
            val discovered = appFunctionManager.searchAppFunctions(AppFunctionSearchSpec(packageNames = setOf(context.packageName)))
            val ids = discovered.map { it.name.functionIdentifier }
            assertThat(ids).containsExactlyElementsIn(AppFunctionsSync.functionIds())

            val names = ids.map { AppFunctionName(context.packageName, it) }
            val initialStates = appFunctionManager.getAppFunctionStates(names)
            assertThat(initialStates.map { it.isEnabled }).containsExactly(false, false, false)

            AppFunctionsSync.sync(appFunctionManager, enabled = true, ids = AppFunctionsSync.functionIds())
            assertThat(appFunctionManager.getAppFunctionStates(names).map { it.isEnabled }).containsExactly(true, true, true)

            AppFunctionsSync.sync(appFunctionManager, enabled = false, ids = AppFunctionsSync.functionIds())
            assertThat(appFunctionManager.getAppFunctionStates(names).map { it.isEnabled }).containsExactly(false, false, false)
        }

    @Test
    fun `executes quickLogMeal, getRemainingMacros, and getTodaySummary end-to-end through AppFunctionManager`(): Unit =
        runBlocking {
            AppFunctionsSync.sync(appFunctionManager, enabled = true, ids = AppFunctionsSync.functionIds())
            seedOatsMeal()

            val logged = executeQuickLog("200g Greek yogurt").deserializeResult(QuickLogMealResult::class.java)
            assertThat(logged.status).isEqualTo("review")
            assertThat(logged.title).isEqualTo("Greek yogurt")
            assertThat(logged.macros).isNull()
            assertThat(logged.remainingKcal).isEqualTo(1600)

            val remaining =
                executeNoArgs(KatekiAppFunctionService.FUNCTION_ID_GET_REMAINING_MACROS)
                    .deserializeResult(RemainingMacrosResult::class.java)
            assertThat(remaining.consumed).isEqualTo(MacroTotals(400, 15, 65, 8))
            assertThat(remaining.pendingMealCount).isEqualTo(1)
            assertThat(remaining.remaining).isEqualTo(MacroTotals(1600, 125, 155, 57))

            val summary =
                executeNoArgs(KatekiAppFunctionService.FUNCTION_ID_GET_TODAY_SUMMARY)
                    .deserializeResult(TodaySummaryResult::class.java)
            assertThat(summary.meals).hasSize(2)
            assertThat(summary.meals.map { it.title }).containsExactly("Oats", "Greek yogurt").inOrder()
        }

    @Test
    fun `maps invalid arguments and disabled setting to typed AppFunctionException errors`(): Unit =
        runBlocking {
            val badArgResponse = executeQuickLog("   ")
            assertThat(badArgResponse).isInstanceOf(ExecuteAppFunctionResponse.Error::class.java)
            assertThat((badArgResponse as ExecuteAppFunctionResponse.Error).error)
                .isInstanceOf(AppFunctionInvalidArgumentException::class.java)

            settings.update { it.copy(appFunctions = false) }
            val disabledResponse = executeNoArgs(KatekiAppFunctionService.FUNCTION_ID_GET_REMAINING_MACROS)
            assertThat(disabledResponse).isInstanceOf(ExecuteAppFunctionResponse.Error::class.java)
            assertThat((disabledResponse as ExecuteAppFunctionResponse.Error).error)
                .isInstanceOf(AppFunctionDisabledException::class.java)
        }

    private suspend fun seedOatsMeal() {
        diary.upsert(
            today,
            Meal(
                id = 1,
                time = LocalTime.of(8, 0),
                title = "Oats",
                state =
                    MealState.Ready(
                        listOf(
                            MealItem(
                                id = 2,
                                foodKey = "oats",
                                name = "Oats",
                                grams = 100.0,
                                per100g = Nutrients(400.0, 15.0, 65.0, 8.0),
                                weightState = WeightState.RAW,
                                source = NutritionSource.USDA,
                            ),
                        ),
                    ),
            ),
        )
    }

    private suspend fun executeNoArgs(functionId: String): ExecuteAppFunctionResponse =
        appFunctionManager.executeAppFunction(
            ExecuteAppFunctionRequest(
                targetPackageName = context.packageName,
                functionIdentifier = functionId,
                functionParameters = AppFunctionData.EMPTY,
            ),
        )

    private suspend fun executeQuickLog(description: String): ExecuteAppFunctionResponse {
        val metadata =
            appFunctionManager
                .searchAppFunctions(
                    AppFunctionSearchSpec(
                        functionNames =
                            setOf(
                                AppFunctionName(context.packageName, KatekiAppFunctionService.FUNCTION_ID_QUICK_LOG_MEAL),
                            ),
                    ),
                ).single()
        return appFunctionManager.executeAppFunction(
            ExecuteAppFunctionRequest(
                targetPackageName = context.packageName,
                functionIdentifier = metadata.name.functionIdentifier,
                functionParameters =
                    AppFunctionData
                        .Builder(metadata.parameters, metadata.components)
                        .setString("description", description)
                        .build(),
            ),
        )
    }

    private fun <T : Any> ExecuteAppFunctionResponse.deserializeResult(type: Class<T>): T {
        assertThat(this).isInstanceOf(ExecuteAppFunctionResponse.Success::class.java)
        return (this as ExecuteAppFunctionResponse.Success)
            .returnValue
            .getAppFunctionData(ExecuteAppFunctionResponse.Success.PROPERTY_RETURN_VALUE)!!
            .deserialize(type)
    }
}
