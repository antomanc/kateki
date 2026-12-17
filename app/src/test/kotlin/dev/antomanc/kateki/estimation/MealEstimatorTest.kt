package dev.antomanc.kateki.estimation

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.ai.EstimationException
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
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
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class MealEstimatorTest {
    private val monday = LocalDate.of(2026, 12, 7)
    private val tuesday = monday.plusDays(1)
    private val diary = InMemoryDiaryRepository()
    private val settings =
        InMemorySettingsRepository(UserSettings(ThemePreference.SYSTEM, DietPreferences(DietaryProfile.VEGAN)))
    private var schedules = 0

    /** Answers for each input text; a missing one means the network is down. */
    private val answers = mutableMapOf<String, MealEstimate>()
    private val asked = mutableListOf<String>()
    private val engine =
        object : MealEstimationEngine {
            override suspend fun estimate(
                input: MealInput,
                diet: DietPreferences,
            ): MealEstimate {
                asked += input.text
                return answers[input.text] ?: throw EstimationException("offline", EstimationErrorReason.OFFLINE)
            }

            override suspend fun refine(
                meal: Meal,
                instruction: String,
                diet: DietPreferences,
            ) = error("not used")
        }
    private val estimator = MealEstimator(diary, settings, engine) { schedules++ }

    private fun meal(
        id: Long,
        text: String,
        status: MealStatus = MealStatus.PENDING,
    ) = Meal(
        id,
        LocalTime.of(12, id.toInt()),
        text,
        when (status) {
            MealStatus.PENDING -> MealState.Pending(MealInput(text))
            MealStatus.QUEUED -> MealState.Queued(MealInput(text))
            MealStatus.REVIEW -> MealState.Review(MealState.Ready(emptyList(), input = MealInput(text)))
            MealStatus.READY -> MealState.Ready(emptyList(), input = MealInput(text))
            MealStatus.ERROR -> MealState.Failed(MealInput(text), EstimationErrorReason.PROVIDER)
        },
    )

    private fun answer(text: String) {
        val item = MealItem(1, text, text, 100.0, Nutrients(100.0, 1.0, 20.0, 1.0), WeightState.COOKED, NutritionSource.USDA)
        answers[text] = MealEstimate(text.uppercase(), listOf(item))
    }

    private suspend fun statusOf(
        day: LocalDate,
        id: Long,
    ) = diary
        .meals(day)
        .first()
        .single { it.id == id }
        .status

    @Test
    fun `offline meals queue, and draining estimates them oldest first once the network is back`() =
        runTest {
            assertThat(estimator.submit(monday, meal(1, "riso"))).isEqualTo(EstimateOutcome.Queued)
            assertThat(estimator.submit(tuesday, meal(2, "tofu"))).isEqualTo(EstimateOutcome.Queued)
            assertThat(schedules).isEqualTo(2)
            assertThat(statusOf(monday, 1)).isEqualTo(MealStatus.QUEUED)

            answer("riso")
            assertThat(estimator.drainQueue()).isFalse()
            assertThat(statusOf(monday, 1)).isEqualTo(MealStatus.REVIEW)
            assertThat(statusOf(tuesday, 2)).isEqualTo(MealStatus.QUEUED)

            answer("tofu")
            assertThat(estimator.drainQueue()).isTrue()
            assertThat(
                diary
                    .meals(tuesday)
                    .first()
                    .single()
                    .title,
            ).isEqualTo("TOFU")
            // The worker itself never re-schedules: it asks WorkManager to retry instead.
            assertThat(schedules).isEqualTo(2)
            assertThat(asked).containsExactly("riso", "tofu", "riso", "tofu", "tofu").inOrder()
        }

    @Test
    fun `meals a killed process left pending join the queue at start`() =
        runTest {
            diary.upsert(monday, meal(1, "riso"))
            diary.upsert(monday, meal(2, "pane", MealStatus.READY))

            estimator.recoverInterrupted()

            assertThat(statusOf(monday, 1)).isEqualTo(MealStatus.QUEUED)
            assertThat(statusOf(monday, 2)).isEqualTo(MealStatus.READY)
            assertThat(schedules).isEqualTo(1)
        }

    @Test
    fun `other failures are errors, not queued`() =
        runTest {
            val outcome =
                MealEstimator(diary, settings, FailingEngine(EstimationErrorReason.AUTH)) { schedules++ }
                    .submit(monday, meal(1, "riso"))

            assertThat(outcome).isInstanceOf(EstimateOutcome.Failed::class.java)
            assertThat(statusOf(monday, 1)).isEqualTo(MealStatus.ERROR)
            assertThat(schedules).isEqualTo(0)
        }

    @Test
    fun `a provider that took too long is an error, not queued for the network`() =
        runTest {
            val outcome =
                MealEstimator(diary, settings, FailingEngine(EstimationErrorReason.TIMEOUT)) { schedules++ }
                    .submit(monday, meal(1, "riso"))

            assertThat(outcome).isInstanceOf(EstimateOutcome.Failed::class.java)
            assertThat(statusOf(monday, 1)).isEqualTo(MealStatus.ERROR)
            assertThat(schedules).isEqualTo(0)
        }

    @Test
    fun `a queued meal that outlasts its budget ends in error instead of being cut off by the worker`() =
        runTest {
            diary.upsert(monday, meal(1, "riso", MealStatus.QUEUED))

            assertThat(MealEstimator(diary, settings, SlowEngine()) { schedules++ }.drainQueue()).isTrue()

            val meal = diary.meals(monday).first().single()
            assertThat(meal.status).isEqualTo(MealStatus.ERROR)
            assertThat(meal.errorReason).isEqualTo(EstimationErrorReason.TIMEOUT)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a worker stopped mid-estimate leaves the meal queued, not pending`() =
        runTest {
            diary.upsert(monday, meal(1, "riso", MealStatus.QUEUED))
            val drain = launch { MealEstimator(diary, settings, SlowEngine()) { schedules++ }.drainQueue() }
            runCurrent()
            assertThat(statusOf(monday, 1)).isEqualTo(MealStatus.PENDING)

            drain.cancelAndJoin()

            assertThat(statusOf(monday, 1)).isEqualTo(MealStatus.QUEUED)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a retry while the meal is being estimated does nothing`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val estimator = MealEstimator(diary, settings, GatedEngine(gate, asked)) { schedules++ }
            val meal = meal(1, "riso", MealStatus.ERROR)
            diary.upsert(monday, meal)
            val first = async { estimator.retry(monday, meal) }
            runCurrent()

            assertThat(estimator.retry(monday, meal)).isEqualTo(EstimateOutcome.AlreadyInFlight)
            gate.complete(Unit)

            assertThat(first.await()).isEqualTo(EstimateOutcome.Ready)
            assertThat(asked).containsExactly("riso")
            assertThat(statusOf(monday, 1)).isEqualTo(MealStatus.REVIEW)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a cancelled estimate releases the meal for the next retry`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val estimator = MealEstimator(diary, settings, GatedEngine(gate, asked)) { schedules++ }
            val meal = meal(1, "riso", MealStatus.ERROR)
            diary.upsert(monday, meal)
            val stuck = launch { estimator.retry(monday, meal) }
            runCurrent()
            stuck.cancelAndJoin()

            gate.complete(Unit)

            assertThat(estimator.retry(monday, meal)).isEqualTo(EstimateOutcome.Ready)
            assertThat(asked).containsExactly("riso", "riso")
        }

    @Test
    fun `a stale retry tap on a meal the worker has just estimated changes nothing`() =
        runTest {
            val queued = meal(1, "riso", MealStatus.QUEUED)
            diary.upsert(monday, queued)
            answer("riso")
            assertThat(estimator.drainQueue()).isTrue()
            answers.remove("riso")

            assertThat(estimator.retry(monday, queued)).isEqualTo(EstimateOutcome.Settled)

            val saved = diary.meals(monday).first().single()
            assertThat(saved.status).isEqualTo(MealStatus.REVIEW)
            assertThat(saved.title).isEqualTo("RISO")
            assertThat(asked).containsExactly("riso")
        }

    @Test
    fun `a retry of a deleted meal does nothing`() =
        runTest {
            val failed = meal(1, "riso", MealStatus.ERROR)
            diary.upsert(monday, failed)
            diary.delete(monday, failed.id)

            assertThat(estimator.retry(monday, failed)).isEqualTo(EstimateOutcome.Settled)
            assertThat(asked).isEmpty()
        }

    @Test
    fun `nothing to recover asks for no run`() =
        runTest {
            estimator.recoverInterrupted()

            assertThat(schedules).isEqualTo(0)
        }

    private class SlowEngine : MealEstimationEngine {
        override suspend fun estimate(
            input: MealInput,
            diet: DietPreferences,
        ): MealEstimate = awaitCancellation()

        override suspend fun refine(
            meal: Meal,
            instruction: String,
            diet: DietPreferences,
        ): MealEstimate = awaitCancellation()
    }

    /** Answers every meal once [gate] opens, recording what it was asked. */
    private class GatedEngine(
        private val gate: CompletableDeferred<Unit>,
        private val asked: MutableList<String>,
    ) : MealEstimationEngine {
        override suspend fun estimate(
            input: MealInput,
            diet: DietPreferences,
        ): MealEstimate {
            asked += input.text
            gate.await()
            return MealEstimate(input.text.uppercase(), emptyList())
        }

        override suspend fun refine(
            meal: Meal,
            instruction: String,
            diet: DietPreferences,
        ): MealEstimate = awaitCancellation()
    }

    private class FailingEngine(
        private val reason: EstimationErrorReason,
    ) : MealEstimationEngine {
        override suspend fun estimate(
            input: MealInput,
            diet: DietPreferences,
        ) = throw EstimationException("failed", reason)

        override suspend fun refine(
            meal: Meal,
            instruction: String,
            diet: DietPreferences,
        ) = throw EstimationException("failed", reason)
    }
}
