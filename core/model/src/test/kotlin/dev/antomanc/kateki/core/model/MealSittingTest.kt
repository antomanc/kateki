package dev.antomanc.kateki.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class MealSittingTest {
    private fun meal(
        id: Long,
        time: String,
        title: String,
        kcal: Double,
        groupId: String? = null,
    ): Meal {
        val item =
            MealItem(
                id = id * 10,
                foodKey = "f$id",
                name = title,
                grams = 100.0,
                per100g = Nutrients(kcal, 10.0, 20.0, 5.0),
                weightState = WeightState.AS_SERVED,
                source = NutritionSource.CURATED,
            )
        return Meal(id, LocalTime.parse(time), title, MealState.Ready(listOf(item)), groupId = groupId)
    }

    @Test
    fun `groups peers by shared groupId and preserves order`() {
        val m1 = meal(1, "07:45", "Porridge", 315.0)
        val m2 = meal(2, "13:15", "Crackers", 120.0, groupId = "g1")
        val m3 = meal(3, "13:20", "Riso", 468.0, groupId = "g1")
        val m4 = meal(4, "16:40", "Mela", 185.0)

        val sittings = MealSittings.group(listOf(m1, m2, m3, m4))

        assertEquals(3, sittings.size)
        assertFalse(sittings[0].isGroup)
        assertTrue(sittings[1].isGroup)
        assertEquals(listOf(m2, m3), sittings[1].meals)
        assertEquals(LocalTime.of(13, 15), sittings[1].startTime)
        assertEquals(LocalTime.of(13, 20), sittings[1].endTime)
        assertEquals(588, sittings[1].totalKcalRounded)
        assertFalse(sittings[2].isGroup)
    }

    @Test
    fun `single remaining entry with groupId collapses to standalone sitting`() {
        val orphan = meal(2, "13:15", "Crackers", 120.0, groupId = "g1")
        val sittings = MealSittings.group(listOf(orphan))

        assertEquals(1, sittings.size)
        assertFalse(sittings[0].isGroup)
        assertNull(sittings[0].groupId)
        assertEquals("m:2", sittings[0].key)
    }

    @Test
    fun `autoJoinTarget matches within 30 minute gap and 75 minute total span`() {
        val m1 = meal(1, "13:00", "Crackers", 120.0, groupId = "g1")
        val m2 = meal(2, "13:25", "Riso", 440.0, groupId = "g1")

        // 25 min after m2, 50 min after m1 -> joins
        assertEquals("g:g1", MealSittings.autoJoinTarget(listOf(m1, m2), LocalTime.of(13, 50))?.key)
        // 30 min after m2, 55 min after m1 -> boundary joins
        assertEquals("g:g1", MealSittings.autoJoinTarget(listOf(m1, m2), LocalTime.of(13, 55))?.key)
        // 31 min after m2 -> gap exceeded
        assertNull(MealSittings.autoJoinTarget(listOf(m1, m2), LocalTime.of(13, 56)))
    }

    @Test
    fun `autoJoinTarget caps total sitting span at 75 minutes`() {
        val m1 = meal(1, "13:00", "Crackers", 120.0, groupId = "g1")
        val m2 = meal(2, "13:30", "Riso", 440.0, groupId = "g1")
        val m3 = meal(3, "13:55", "Mela", 80.0, groupId = "g1")

        // 20 min after m3, 75 min after m1 -> boundary joins
        assertEquals("g:g1", MealSittings.autoJoinTarget(listOf(m1, m2, m3), LocalTime.of(14, 15))?.key)
        // 21 min after m3, 76 min after m1 -> span exceeded
        assertNull(MealSittings.autoJoinTarget(listOf(m1, m2, m3), LocalTime.of(14, 16)))
    }

    @Test
    fun `autoJoinTarget ignores meals logged in the future`() {
        val m1 = meal(1, "14:00", "Riso", 440.0)
        assertNull(MealSittings.autoJoinTarget(listOf(m1), LocalTime.of(13, 45)))
    }

    @Test
    fun `previousSittingFor returns preceding sitting only for nearby standalone meals`() {
        val m1 = meal(1, "08:00", "Porridge", 315.0)
        val m2 = meal(2, "13:15", "Crackers", 120.0, groupId = "g1")
        val m3 = meal(3, "13:20", "Riso", 468.0, groupId = "g1")
        val m4 = meal(4, "14:10", "Mela", 80.0)
        val m5 = meal(5, "17:00", "Yogurt", 120.0)
        val sittings = MealSittings.group(listOf(m1, m2, m3, m4, m5))

        assertNull(MealSittings.previousSittingFor(sittings, 1))
        assertNull(MealSittings.previousSittingFor(sittings, 2))
        assertNull(MealSittings.previousSittingFor(sittings, 3))
        assertEquals("g:g1", MealSittings.previousSittingFor(sittings, 4)?.key)
        assertNull(MealSittings.previousSittingFor(sittings, 5))
    }

    @Test
    fun `presetName joins up to two titles and elides the rest`() {
        val two =
            MealSitting(
                "g:1",
                "1",
                listOf(meal(1, "13:15", "Crackers", 120.0, "1"), meal(2, "13:20", "Riso", 440.0, "1")),
            )
        val three =
            MealSitting(
                "g:1",
                "1",
                listOf(
                    meal(1, "13:15", "Crackers", 120.0, "1"),
                    meal(2, "13:20", "Riso", 440.0, "1"),
                    meal(3, "13:35", "Mela", 80.0, "1"),
                ),
            )

        assertEquals("Crackers, Riso", MealSittings.presetName(two))
        assertEquals("Crackers, Riso…", MealSittings.presetName(three))
    }

    @Test
    fun `shiftTimes preserves relative offsets between sitting entries`() {
        val m1 = meal(1, "12:45", "Crackers", 120.0, "g1")
        val m2 = meal(2, "13:05", "Riso", 440.0, "g1")
        val m3 = meal(3, "13:15", "Mela", 80.0, "g1")

        val shifted = MealSittings.shiftTimes(listOf(m1, m2, m3), LocalTime.of(14, 0))

        assertEquals(
            listOf(LocalTime.of(14, 0), LocalTime.of(14, 20), LocalTime.of(14, 30)),
            shifted.map { it.time },
        )
        assertEquals(
            LocalTime.of(14, 0) to LocalTime.of(14, 30),
            MealSittings.shiftedRange(MealSitting("g:g1", "g1", listOf(m1, m2, m3)), LocalTime.of(14, 0)),
        )
    }

    @Test
    fun `shiftTimes handles single-entry sitting and clamps near midnight without wraparound`() {
        val single = meal(1, "08:15", "Porridge", 300.0)
        assertEquals(listOf(LocalTime.of(9, 30)), MealSittings.shiftTimes(listOf(single), LocalTime.of(9, 30)).map { it.time })

        val m1 = meal(1, "20:00", "Cena", 500.0, "g1")
        val m2 = meal(2, "20:20", "Yogurt", 150.0, "g1")
        val late = MealSittings.shiftTimes(listOf(m1, m2), LocalTime.of(23, 50))
        assertEquals(listOf(LocalTime.of(23, 50), LocalTime.of(23, 59)), late.map { it.time })
        assertEquals(emptyList<Meal>(), MealSittings.shiftTimes(emptyList(), LocalTime.NOON))
    }
}
