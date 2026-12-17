package dev.antomanc.kateki.ui.trend

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.InMemoryWeightRepository
import dev.antomanc.kateki.core.data.plan.InMemoryPlanRepository
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Micronutrients
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Supplement
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.plan.PlanRepositories
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class TrendViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val rome = ZoneId.of("Europe/Rome")
    private var now = Instant.parse("2026-12-04T07:30:00Z")
    private val clock =
        object : Clock() {
            override fun getZone(): ZoneId = rome

            override fun withZone(zone: ZoneId?): Clock = this

            override fun instant(): Instant = now
        }
    private val today = LocalDate.of(2026, 12, 4)
    private val settings =
        InMemorySettingsRepository(UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN)))
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private val weights = InMemoryWeightRepository()
    private var syncs = 0
    private val copied = mutableListOf<String>()
    private lateinit var viewModel: TrendViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel =
            TrendViewModel(
                PlanRepositories(settings, InMemoryPlanRepository(), weights, diary),
                ids,
                clock,
                syncWeights = { syncs++ },
                copyText = { copied += it },
            )
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.subscribe() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
    }

    private val state get() = viewModel.state.value

    private suspend fun seedFlatFortnight() {
        for (d in 14 downTo 1) {
            val date = today.minusDays(d.toLong())
            val item =
                MealItem(ids.next(), "base", "Meal", 100.0, Nutrients(2200.0, 140.0, 260.0, 65.0), WeightState.COOKED, NutritionSource.CREA)
            diary.upsert(date, Meal(ids.next(), LocalTime.of(13, 0), "Meal", MealState.Ready(listOf(item))))
            weights.log(date, 75.0)
        }
    }

    @Test
    fun `a flat fortnight gives the trend weight and the expenditure`() =
        runTest(dispatcher) {
            subscribe()
            seedFlatFortnight()
            advanceUntilIdle()

            assertThat(state.snapshot?.latestEwmaKg).isWithin(0.05).of(75.0)
            assertThat(state.snapshot?.estimatedTdee).isEqualTo(2200)
        }

    @Test
    fun `copying for the coach puts the last fortnight on the clipboard as Markdown`() =
        runTest(dispatcher) {
            subscribe()
            seedFlatFortnight()
            advanceUntilIdle()

            viewModel.onCopyForCoach()
            advanceUntilIdle()

            val text = copied.single()
            assertThat(text).startsWith("# Kateki food log: 2026-11-21 to 2026-12-04\n")
            assertThat(text).contains("| Sat 2026-11-21 | - | 2200 |")
            assertThat(text).contains("| Fri 2026-12-04 | - | not logged |")
            assertThat(text).contains("- Trend weight 75.0 kg")
            assertThat(text).contains("- Diet: vegan")
        }

    @Test
    fun `a copy after midnight covers the new day with its own trend, whatever the screen still shows`() =
        runTest(dispatcher) {
            subscribe()
            seedFlatFortnight()
            advanceUntilIdle()
            now = now.plusSeconds(24 * 3600)

            viewModel.onCopyForCoach()
            advanceUntilIdle()

            val text = copied.single()
            assertThat(text).startsWith("# Kateki food log: 2026-11-22 to 2026-12-05\n")
            assertThat(text).contains("- Trend weight 75.0 kg")
            assertThat(text).contains("## Last 7 days")
        }

    @Test
    fun `a weigh-in lands on today and showing the tab syncs and follows the date`() =
        runTest(dispatcher) {
            subscribe()
            viewModel.onLogWeight(74.6)
            advanceUntilIdle()
            assertThat(
                weights.weights
                    .first()
                    .single()
                    .date,
            ).isEqualTo(today)
            assertThat(state.todayWeightKg).isEqualTo(74.6)

            now = today.plusDays(1).atTime(8, 0).toInstant(ZoneOffset.ofHours(1))
            viewModel.onShown()
            advanceUntilIdle()
            assertThat(syncs).isEqualTo(1)
            assertThat(
                state.snapshot
                    ?.weeklySummary
                    ?.dailyBars
                    ?.last()
                    ?.date,
            ).isEqualTo(today)
        }

    @Test
    fun `the nutrient panel averages the week's complete days, with the supplements taken on them`() =
        runTest(dispatcher) {
            subscribe()
            val since = today.minusDays(1)
            settings.update { it.copy(supplements = listOf(Supplement(1, "B12", mapOf(Nutrient.VITAMIN_B12 to 50.0), since = since))) }
            for (d in 4 downTo 1) {
                val item =
                    MealItem(
                        ids.next(),
                        "usda_1",
                        "Lentils",
                        100.0,
                        Nutrients(2200.0, 140.0, 260.0, 65.0),
                        WeightState.COOKED,
                        NutritionSource.USDA,
                        micronutrientsPer100g = Micronutrients(mapOf(Nutrient.IRON to 12.0)),
                    )
                diary.upsert(today.minusDays(d.toLong()), Meal(ids.next(), LocalTime.NOON, "Lentils", MealState.Ready(listOf(item))))
            }
            // A day barely started is not complete, and does not count.
            diary.upsert(
                today,
                Meal(ids.next(), LocalTime.of(8, 0), "Coffee", MealState.Ready(emptyList())),
            )
            advanceUntilIdle()

            val report = state.nutrients!!
            assertThat(report.days).isEqualTo(4)
            val iron = report.statuses.single { it.nutrient == Nutrient.IRON }
            assertThat(iron.average!!).isWithin(1e-9).of(12.0)
            // Taken on the last complete day only, of four.
            val b12 = report.statuses.single { it.nutrient == Nutrient.VITAMIN_B12 }
            assertThat(b12.fromSupplements).isWithin(1e-9).of(12.5)
        }

    @Test
    fun `the oldest day of the week brings its meals to the nutrient panel`() =
        runTest(dispatcher) {
            subscribe()
            for (d in 7 downTo 5) {
                val item =
                    MealItem(
                        ids.next(),
                        "usda_1",
                        "Lentils",
                        100.0,
                        Nutrients(2200.0, 140.0, 260.0, 65.0),
                        WeightState.COOKED,
                        NutritionSource.USDA,
                        micronutrientsPer100g = Micronutrients(mapOf(Nutrient.IRON to 12.0)),
                    )
                diary.upsert(today.minusDays(d.toLong()), Meal(ids.next(), LocalTime.NOON, "Lentils", MealState.Ready(listOf(item))))
            }
            advanceUntilIdle()

            val report = state.nutrients!!
            assertThat(state.snapshot!!.weeklySummary.completeDays).contains(today.minusDays(7))
            assertThat(report.days).isEqualTo(3)
            assertThat(report.statuses.single { it.nutrient == Nutrient.IRON }.average!!).isWithin(1e-9).of(12.0)
        }

    @Test
    fun `reviewing a day recalculates the week and can be undone`() =
        runTest(dispatcher) {
            subscribe()
            seedFlatFortnight()
            advanceUntilIdle()
            viewModel.onReview(today.minusDays(1), dev.antomanc.kateki.core.model.IntakeReview.INCOMPLETE)
            advanceUntilIdle()
            assertThat(state.snapshot!!.weeklySummary.daysLogged).isEqualTo(6)
            viewModel.onReview(today.minusDays(1), null)
            advanceUntilIdle()
            assertThat(state.snapshot!!.weeklySummary.daysLogged).isEqualTo(7)
        }
}
