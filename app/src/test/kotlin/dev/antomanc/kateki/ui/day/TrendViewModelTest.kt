package dev.antomanc.kateki.ui.day

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.InMemoryWeightRepository
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.GoalMode
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightGoal
import dev.antomanc.kateki.core.model.WeightState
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
        InMemorySettingsRepository(UserSettings(ThemePreference.WASHI, DietPreferences(DietaryProfile.VEGAN), Targets.DEFAULT))
    private val ids = SequentialIds(start = 1_000)
    private val diary = InMemoryDiaryRepository()
    private val weights = InMemoryWeightRepository()
    private var syncs = 0
    private lateinit var viewModel: TrendViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = TrendViewModel(settings, weights, diary, ids, clock) { syncs++ }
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
            diary.upsert(date, Meal(ids.next(), LocalTime.of(13, 0), "Meal", listOf(item), MealStatus.READY))
            weights.log(date, 75.0)
        }
    }

    @Test
    fun `without a goal the trend and TDEE show but nothing is proposed`() =
        runTest(dispatcher) {
            subscribe()
            seedFlatFortnight()
            advanceUntilIdle()

            assertThat(state.snapshot?.latestEwmaKg).isWithin(0.05).of(75.0)
            assertThat(state.snapshot?.estimatedTdee).isEqualTo(2200)
            assertThat(state.snapshot?.proposal).isNull()
        }

    @Test
    fun `with a cut goal the proposal applies to the targets in one tap`() =
        runTest(dispatcher) {
            subscribe()
            seedFlatFortnight()
            settings.update { it.copy(goal = WeightGoal(mode = GoalMode.CUT, weeklyRateKg = -0.4)) }
            advanceUntilIdle()

            val proposal = state.snapshot?.proposal
            assertThat(proposal).isNotNull()
            assertThat(proposal!!.targets.kcal).isLessThan(Targets.DEFAULT.kcal)

            viewModel.onApplyTargetProposal()
            advanceUntilIdle()
            assertThat(settings.settings.first().targets).isEqualTo(proposal.targets)
            assertThat(state.toast?.message).isEqualTo(DayMessage.AdaptiveTargetsApplied(proposal.targets.kcal))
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
}
