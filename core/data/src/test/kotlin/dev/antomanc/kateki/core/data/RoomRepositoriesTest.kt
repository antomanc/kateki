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
    fun `search history keeps the last portion across the full diary and updates after deletion`() =
        runTest {
            val old = item(11, "custom:cookie", 40.0)
            val latest = old.copy(id = 12, grams = 55.0)
            val raw = old.copy(id = 13, weightState = WeightState.RAW)
            diary.upsert(today.minusYears(1), meal(1, 8, listOf(old, raw)))
            diary.upsert(today, meal(2, 10, listOf(latest)))
            diary.upsert(today.plusDays(1), meal(3, 10, listOf(item(14, "later", 20.0))))
            diary.foodHistory(today).test {
                assertThat(awaitItem()).containsExactly(latest, raw).inOrder()
                diary.delete(today, 2)
                assertThat(awaitItem()).containsExactly(old, raw).inOrder()
            }
        }

    @Test
    fun `replaceMeals handles multi-day batches, cross-day moves, and undo rollback atomically`() =
        runTest {
            val end = today.plusDays(7)
            val a = meal(1, 8, listOf(item(11, "a", 30.0)))
            val b = meal(2, 8, listOf(item(12, "a", 30.0)))
            val saved = meal(3, 10)
            diary.upsert(end, saved)
            diary.mealsInRange(today, end).test {
                val before = awaitItem()
                diary.replaceMeals(emptyList(), listOf(DatedMeal(today, a), DatedMeal(end, b)))
                val afterCopy = awaitItem()
                assertThat(afterCopy).containsExactly(today, listOf(a), end, listOf(b, saved))

                val movedA = meal(4, 14, listOf(item(14, "a", 30.0)))
                diary.replaceMeals(listOf(a.id), listOf(DatedMeal(end, movedA)))
                assertThat(awaitItem()).containsExactly(end, listOf(b, saved, movedA))

                diary.replaceMeals(listOf(movedA.id), listOf(DatedMeal(today, a)))
                assertThat(awaitItem()).isEqualTo(afterCopy)

                diary.replaceMeals(listOf(a.id, b.id), emptyList())
                assertThat(awaitItem()).isEqualTo(before)
            }
        }

    @Test
    fun `chart totals match the diary after rounding each meal and isolate dates and pending items`() =
        runTest {
            val yesterday = today.minusDays(1)
            val a = meal(1, 8, listOf(item(12, "one", 50.3), item(11, "two", 50.3)))
            val b = meal(2, 9, listOf(item(13, "other", 100.6)))
            diary.upsert(today, a)
            diary.upsert(today, b)
            diary.upsert(yesterday, meal(3, 10, listOf(item(14, "tea", 200.0, 0.0))))
            diary.upsert(today, meal(4, 10).markPending(MealInput("test")))
            diary.upsert(today.plusDays(1), meal(5, 10, listOf(item(15, "future", 150.0))))
            diary.dailyTotals(yesterday, today).test {
                val totals = awaitItem()
                assertThat(totals.keys).containsExactly(yesterday, today)
                assertThat(totals[today]).isEqualTo(a.totals + b.totals)
                assertThat(totals[today]?.kcal).isEqualTo(202)
                assertThat(totals[yesterday]?.kcal).isEqualTo(0)
                diary.delete(today, a.id)
                assertThat(awaitItem()[today]).isEqualTo(b.totals)
            }
        }

    @Test
    fun `logged dates include only ready meals once and follow status changes`() =
        runTest {
            val yesterday = today.minusDays(1)
            diary.upsert(today, meal(1, 8))
            diary.upsert(today, meal(2, 12))
            diary.upsert(yesterday, meal(3, 10).markPending(MealInput("test")))
            diary.upsert(today.plusDays(1), meal(4, 8))
            diary.loggedDates(yesterday, today).test {
                assertThat(awaitItem()).containsExactly(today)
                diary.upsert(yesterday, meal(3, 10))
                assertThat(awaitItem()).containsExactly(yesterday, today)
                diary.delete(yesterday, 3)
                assertThat(awaitItem()).containsExactly(today)
            }
        }

    @Test
    fun `a proposed meal survives storage without entering the food history or totals`() =
        runTest {
            val saved = meal(1, 8, listOf(item(3, "milk", 206.0)))
            val review = saved.copy(state = MealState.Review(saved.state as MealState.Ready))
            diary.upsert(today, review)
            val restored = diary.meals(today).first().single()
            assertThat(restored).isEqualTo(review)
            assertThat(restored.totalKcalRounded).isEqualTo(0)
            assertThat(diary.foodHistory(today).first()).isEmpty()
        }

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
    fun `a logged product is remembered once with its label values`() =
        runTest {
            val pack = item(1, "off_8003170012345", 125.0, kcal = 150.0)
            val tofu = pack.copy(name = "Tofu al naturale · Conad", source = NutritionSource.OFF)

            memory.rememberProduct(tofu)
            memory.rememberProduct(tofu.copy(grams = 250.0))
            val kept = memory.top(5).single()
            assertThat(kept.preferredName).isEqualTo("Tofu al naturale · Conad")
            assertThat(kept.typicalGrams).isEqualTo(125.0)
            assertThat(kept.per100g.kcal).isEqualTo(150.0)
            assertThat(kept.correctionCount).isEqualTo(0)
        }

    @Test
    fun `saved products are listed newest first, removed and restored exactly`() =
        runTest {
            val soy = item(1, "off_1", 200.0, kcal = 33.0).copy(name = "Bevanda di soia", source = NutritionSource.OFF)
            val tofu = item(2, "off_2", 125.0, kcal = 150.0).copy(name = "Tofu", source = NutritionSource.OFF)
            memory.rememberProduct(soy)
            memory.rememberProduct(tofu)

            memory.memories.test {
                assertThat(awaitItem().map { it.canonicalKey }).containsExactly("off_1", "off_2")

                val removed = memory.remove("off_1")
                assertThat(removed?.canonicalKey).isEqualTo("off_1")
                assertThat(awaitItem().map { it.canonicalKey }).containsExactly("off_2")
                assertThat(memory.remove("off_1")).isNull()

                memory.restore(checkNotNull(removed))
                assertThat(awaitItem().map { it.canonicalKey }).containsExactly("off_1", "off_2")
            }
        }

    @Test
    fun `undoing a forget keeps a product scanned again meanwhile`() =
        runTest {
            val soy = item(1, "off_1", 200.0, kcal = 33.0).copy(name = "Bevanda di soia", source = NutritionSource.OFF)
            memory.rememberProduct(soy)
            val forgotten = memory.top(5).single()
            memory.remove(forgotten.canonicalKey)
            memory.rememberProduct(soy.copy(name = "Bevanda di soia nuova"))
            val rescanned = memory.top(5).single()

            memory.restore(forgotten)

            assertThat(memory.top(5)).containsExactly(rescanned)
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
