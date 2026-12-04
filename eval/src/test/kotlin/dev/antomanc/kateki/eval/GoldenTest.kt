package dev.antomanc.kateki.eval

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GoldenTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val meals =
        (1..200).map { LoadedMeal(GoldenMeal("meal-$it", text = "x", truth = Truth(1.0, 0.0, 0.0, 0.0)), "set", File(".")) }

    @Test
    fun `dev and holdout split every set about 70 to 30, the same way every time`() {
        val dev = Golden.select(meals, Split.DEV)
        val holdout = Golden.select(meals, Split.HOLDOUT)

        assertThat(dev.size + holdout.size).isEqualTo(meals.size)
        assertThat(dev.map { it.meal.id }).containsNoneIn(holdout.map { it.meal.id })
        assertThat(holdout.size).isIn(40..80)
        assertThat(Golden.select(meals, Split.HOLDOUT)).isEqualTo(holdout)
    }

    @Test
    fun `a sample is stable and stays inside its split`() {
        val sample = Golden.select(meals, Split.DEV, sample = 10)

        assertThat(sample).hasSize(10)
        assertThat(sample).isEqualTo(Golden.select(meals, Split.DEV, sample = 10))
        assertThat(sample.map { Golden.splitOf(it.meal.id) }.toSet()).containsExactly(Split.DEV)
    }

    @Test
    fun `ids must be unique across sets`() {
        val set = """{"meals":[{"id":"x","text":"t","truth":{"kcal":1,"protein":0,"carbs":0,"fat":0}}]}"""
        val a = temp.newFile("a.json").apply { writeText(set) }
        val b = temp.newFile("b.json").apply { writeText(set) }

        val error = runCatching { Golden.loadAll(listOf(a, b)) }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
    }
}
