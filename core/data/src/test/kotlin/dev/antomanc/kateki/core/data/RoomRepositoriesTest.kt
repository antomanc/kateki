package dev.antomanc.kateki.core.data

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.plan.RoomPlanRepository
import dev.antomanc.kateki.core.data.plan.targetsOn
import dev.antomanc.kateki.core.model.Clarification
import dev.antomanc.kateki.core.model.ClarificationOption
import dev.antomanc.kateki.core.model.DayKind
import dev.antomanc.kateki.core.model.DayTargets
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealInput
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealState
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.PlanBudget
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.TrainingSplit
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class RoomRepositoriesTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 4)
    private val database = KatekiDatabase.inMemory()
    private val diary = RoomDiaryRepository(database, clock)
    private val presets = RoomPresetRepository(database, clock)
    private val memory = RoomFoodMemoryRepository(database, clock)
    private val plan = RoomPlanRepository(database)
    private val weights = RoomWeightRepository(database, clock)

    @After
    fun close() = database.close()

    private fun item(
        id: Long,
        key: String,
        grams: Double,
        kcal: Double = 100.0,
    ) = MealItem(id, key, key, grams, Nutrients(kcal, 1.0, 2.0, 3.0), WeightState.COOKED, NutritionSource.USDA)

    private fun meal(
        id: Long,
        hour: Int,
        items: List<MealItem> = emptyList(),
        clarification: Clarification? = null,
    ) = Meal(id, LocalTime.of(hour, 30), "m$id", MealState.Ready(items, clarification, MealInput("text $id")))

    @Test
    fun `a meal round-trips with its items in order, its clarification and its input`() =
        runTest {
            val question =
                Clarification(
                    "Soy or oat?",
                    listOf(
                        ClarificationOption("Soy", true, listOf(item(10, "soy", 200.0))),
                        ClarificationOption("Oat", false, listOf(item(11, "oat", 200.0))),
                    ),
                )
            val saved = meal(1, 8, listOf(item(3, "b", 50.0), item(2, "a", 80.0)), question)

            diary.upsert(today, saved)

            assertThat(diary.meals(today).first()).containsExactly(saved)
        }

    @Test
    fun `meals of a day stay sorted by time, and other days stay apart`() =
        runTest {
            diary.upsert(today, meal(1, 13))
            diary.upsert(today, meal(2, 8))
            diary.upsert(today.minusDays(1), meal(3, 9))

            assertThat(diary.meals(today).first().map { it.id }).containsExactly(2L, 1L).inOrder()
            assertThat(diary.meals(today.minusDays(1)).first().map { it.id }).containsExactly(3L)
        }

    @Test
    fun `updateMeal rewrites the items and delete removes them with the meal`() =
        runTest {
            diary.upsert(today, meal(1, 8, listOf(item(2, "a", 80.0), item(3, "b", 50.0))))

            diary.meals(today).test {
                assertThat(awaitItem().single().items).hasSize(2)

                diary.updateMeal(today, 1) { meal -> meal.withItems(meal.items.drop(1)) }
                assertThat(awaitItem().single().items.map { it.id }).containsExactly(3L)

                diary.delete(today, 1)
                assertThat(awaitItem()).isEmpty()
            }
            // The cascade removed the items too: the same ids can be inserted again.
            diary.upsert(today, meal(5, 9, listOf(item(3, "b", 50.0))))
            assertThat(
                diary
                    .meals(today)
                    .first()
                    .single()
                    .items
                    .single()
                    .id,
            ).isEqualTo(3L)
        }

    @Test
    fun `updating a meal with a stale day keeps it on its own day`() =
        runTest {
            val yesterday = today.minusDays(1)
            diary.upsert(yesterday, meal(1, 13))

            diary.updateMeal(today, 1) { it.copy(title = "edited") }

            assertThat(diary.meals(today).first()).isEmpty()
            assertThat(
                diary
                    .meals(yesterday)
                    .first()
                    .single()
                    .title,
            ).isEqualTo("edited")
            assertThat(
                diary
                    .meals(yesterday)
                    .first()
                    .single()
                    .time,
            ).isEqualTo(LocalTime.of(13, 30))
        }

    @Test
    fun `updating a meal that is gone does nothing`() =
        runTest {
            diary.updateMeal(today, 42) { it.copy(title = "ghost") }

            assertThat(diary.meals(today).first()).isEmpty()
        }

    @Test
    fun `saving a preset replaces the one with the same name, and use moves it up`() =
        runTest {
            presets.add(Preset(1, "Porridge", listOf(item(10, "oat", 50.0))))
            presets.add(Preset(2, "Hummus toast", listOf(item(11, "bread", 60.0))))
            presets.add(Preset(3, "porridge", listOf(item(12, "oat", 70.0))))

            presets.recordUse(2)

            val saved = presets.presets.first()
            assertThat(saved.map { it.id }).containsExactly(2L, 3L).inOrder()
            assertThat(
                saved
                    .last()
                    .items
                    .single()
                    .grams,
            ).isEqualTo(70.0)
        }

    @Test
    fun `portions learn across corrections and removals`() =
        runTest {
            val oil = item(1, "usda_171413", 10.0, kcal = 884.0).copy(name = "Olio EVO", isAddedFat = true)

            memory.recordPortion(oil, 6.0)
            memory.recordPortion(oil, 10.0)
            memory.recordRemoval(oil)
            memory.recordPortion(item(2, "usda_169737", 180.0))

            val top = memory.top(5)
            assertThat(top.map { it.canonicalKey }).containsExactly("usda_171413", "usda_169737").inOrder()
            // 6 → (6 + 10) / 2 = 8 → 8 − 8 / 3
            assertThat(top.first().typicalGrams).isWithin(1e-9).of(8.0 - 8.0 / 3)
            assertThat(top.first().correctionCount).isEqualTo(3)
            assertThat(top.first().per100g.kcal).isEqualTo(884.0)
        }

    @Test
    fun `a logged product is remembered once, and its first correction replaces the pack portion`() =
        runTest {
            val pack = item(1, "off_8003170012345", 125.0, kcal = 150.0)
            val tofu = pack.copy(name = "Tofu al naturale · Conad", source = NutritionSource.OFF)

            memory.rememberProduct(tofu)
            memory.rememberProduct(tofu.copy(grams = 250.0))
            val kept = memory.top(5).single()
            assertThat(kept.preferredName).isEqualTo("Tofu al naturale · Conad")
            assertThat(kept.typicalGrams).isEqualTo(125.0)
            assertThat(kept.correctionCount).isEqualTo(0)

            memory.recordPortion(tofu, 200.0)
            val corrected = memory.top(5).single()
            assertThat(corrected.typicalGrams).isEqualTo(200.0)
            assertThat(corrected.correctionCount).isEqualTo(1)

            memory.rememberProduct(tofu)
            assertThat(memory.top(5).single()).isEqualTo(corrected)
        }

    @Test
    fun `learned portions are listed, edited by hand, removed and restored exactly`() =
        runTest {
            val oil = item(1, "usda_171413", 10.0, kcal = 884.0).copy(name = "Olio EVO")
            val pasta = item(2, "usda_169737", 180.0)
            memory.recordPortion(oil, 6.0)
            memory.recordPortion(oil, 10.0)
            memory.recordPortion(pasta)

            memory.memories.test {
                assertThat(awaitItem().map { it.canonicalKey }).containsExactly("usda_171413", "usda_169737").inOrder()

                assertThat(memory.updateGrams("usda_169737", 120.0)).isTrue()
                val edited = awaitItem().single { it.canonicalKey == "usda_169737" }
                assertThat(edited.typicalGrams).isEqualTo(120.0)
                assertThat(edited.correctionCount).isEqualTo(1)
                assertThat(edited.updatedMs).isEqualTo(clock.millis())

                val top = memory.top(5).first()
                val removed = memory.remove(top.canonicalKey)
                assertThat(removed).isEqualTo(top)
                assertThat(awaitItem().map { it.canonicalKey }).containsExactly("usda_169737")
                assertThat(memory.remove(top.canonicalKey)).isNull()
                assertThat(memory.updateGrams(top.canonicalKey, 12.0)).isFalse()

                memory.restore(checkNotNull(removed))
                assertThat(awaitItem().first()).isEqualTo(removed)
            }
        }

    @Test
    fun `undoing a forget keeps what the diary learned meanwhile`() =
        runTest {
            val oil = item(1, "usda_171413", 10.0, kcal = 884.0)
            memory.recordPortion(oil, 6.0)
            val forgotten = memory.top(5).single()
            memory.remove(forgotten.canonicalKey)
            memory.recordPortion(oil, 14.0)
            val relearned = memory.top(5).single()

            memory.restore(forgotten)

            assertThat(memory.top(5)).containsExactly(relearned)
        }

    @Test
    fun `plan budgets are versioned by day and each day reads its own`() =
        runTest {
            assertThat(plan.targetsOn(today).first()).isEqualTo(DayTargets(Targets.DEFAULT, null))

            val first = PlanBudget(PlanBudget.SINCE_ALWAYS, Targets(2300, 140, 264, 76))
            val second = PlanBudget(today, Targets(2100, 150, 220, 70), TrainingSplit(enabled = true))
            plan.put(first)
            plan.put(second)
            plan.put(second.copy(average = Targets(2050, 150, 208, 70)))

            assertThat(plan.budgets.first().map { it.average.kcal }).containsExactly(2300, 2050).inOrder()
            assertThat(
                plan
                    .targetsOn(today.minusDays(1))
                    .first()
                    .targets.kcal,
            ).isEqualTo(2300)
            assertThat(
                plan.budgets
                    .first()
                    .last()
                    .training,
            ).isEqualTo(TrainingSplit(enabled = true))
        }

    @Test
    fun `a day flipped between training and rest persists and goes back to the schedule`() =
        runTest {
            plan.put(PlanBudget(PlanBudget.SINCE_ALWAYS, Targets(2100, 140, 250, 70), TrainingSplit(enabled = true, days = emptySet())))
            assertThat(plan.targetsOn(today).first().kind).isEqualTo(DayKind.REST)

            plan.setDayKind(today, DayKind.TRAINING)
            assertThat(plan.targetsOn(today).first().kind).isEqualTo(DayKind.TRAINING)
            assertThat(plan.dayKinds(today.minusDays(3), today.minusDays(1)).first()).isEmpty()

            plan.setDayKind(today, null)
            assertThat(plan.targetsOn(today).first().kind).isEqualTo(DayKind.REST)
        }

    @Test
    fun `weight logs upsert per day, sort ascending, and delete cleanly`() =
        runTest {
            weights.log(today, 75.4)
            weights.log(today.minusDays(2), 75.8)
            weights.log(today, 75.2)

            val entries = weights.weights.first()
            assertThat(entries.map { it.date to it.weightKg })
                .containsExactly(today.minusDays(2) to 75.8, today to 75.2)
                .inOrder()

            weights.delete(today)
            assertThat(weights.weights.first().map { it.date }).containsExactly(today.minusDays(2))
        }

    @Test
    fun `mealsInRange groups meals across dates and excludes out-of-range days`() =
        runTest {
            diary.upsert(today.minusDays(5), meal(1, 8, listOf(item(11, "a", 100.0))))
            diary.upsert(today.minusDays(2), meal(2, 12, listOf(item(12, "b", 100.0))))
            diary.upsert(today, meal(3, 19, listOf(item(13, "c", 100.0))))

            val grouped = diary.mealsInRange(today.minusDays(3), today).first()
            assertThat(grouped.keys).containsExactly(today.minusDays(2), today)
            assertThat(grouped[today]?.single()?.id).isEqualTo(3L)
        }
}
