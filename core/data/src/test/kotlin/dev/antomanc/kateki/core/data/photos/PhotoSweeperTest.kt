package dev.antomanc.kateki.core.data.photos

import android.net.Uri
import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.RoomDiaryRepository
import dev.antomanc.kateki.core.data.RoomPresetRepository
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.model.Meal
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Preset
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class PhotoSweeperTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val clock = Clock.fixed(Instant.parse("2026-12-04T16:05:00Z"), ZoneId.of("Europe/Rome"))
    private val database = KatekiDatabase.inMemory()

    @After
    fun close() = database.close()

    @Test
    fun `only old photos that nothing points to are deleted`() =
        runTest {
            val photos = temp.newFolder("meal_photos")
            val old = clock.millis() - Duration.ofDays(2).toMillis()

            fun photo(name: String) = File(photos, name).apply { writeBytes(byteArrayOf(1)) }
            val ofMeal = photo("meal.webp").apply { setLastModified(old) }
            val ofUsual = photo("usual.webp").apply { setLastModified(old) }
            val orphan = photo("orphan.webp").apply { setLastModified(old) }
            val draft = photo("draft.webp")
            val uri = { file: File -> Uri.fromFile(file).toString() }
            RoomDiaryRepository(database, clock).upsert(
                LocalDate.of(2026, 12, 4),
                Meal(1, LocalTime.NOON, "Pasta", emptyList(), MealStatus.READY, uri(ofMeal)),
            )
            RoomPresetRepository(database, clock).add(Preset(2, "Colazione", emptyList(), uri(ofUsual)))

            val deleted = PhotoSweeper(database, photos, clock).sweep()

            assertThat(deleted).isEqualTo(1)
            assertThat(photos.list()!!.toList()).containsExactly("meal.webp", "usual.webp", "draft.webp")
            assertThat(orphan.exists()).isFalse()
            assertThat(draft.exists()).isTrue()
        }
}
