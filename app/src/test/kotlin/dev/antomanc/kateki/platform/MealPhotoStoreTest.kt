package dev.antomanc.kateki.platform

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MealPhotoStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver

    private fun store() = MealPhotoStore(File(folder.root, "meal_photos"), Dispatchers.Unconfined)

    @Test
    fun `an imported picture is stored as a private WebP no larger than the stored edge`() =
        runTest {
            val source = folder.newFile("shared.png")
            val picture = Bitmap.createBitmap(2048, 1024, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(180, 120, 60)) }
            source.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }

            val saved = File(Uri.parse(store().import(resolver, Uri.fromFile(source))).path!!)

            assertThat(saved.parentFile).isEqualTo(File(folder.root, "meal_photos"))
            // Written aside and renamed once complete: nothing half-written is left behind.
            assertThat(saved.parentFile!!.listFiles()!!.map { it.name }).containsExactly(saved.name)
            assertThat(saved.extension).isEqualTo("webp")
            val stored = BitmapFactory.decodeFile(saved.path)
            assertThat(maxOf(stored.width, stored.height)).isEqualTo(MealPhotoStore.MAX_EDGE)
        }

    @Test
    fun `a file that is not a picture fails with an IOException and stores nothing`() {
        val garbage = folder.newFile("note.jpg").apply { writeText("not a picture") }

        assertThrows(IOException::class.java) { runBlocking { store().import(resolver, Uri.fromFile(garbage)) } }
        assertThat(File(folder.root, "meal_photos").listFiles().orEmpty()).isEmpty()
    }

    @Test
    fun `a picture that is gone fails with an IOException`() {
        val missing = Uri.fromFile(File(folder.root, "gone.jpg"))

        assertThrows(IOException::class.java) { runBlocking { store().import(resolver, missing) } }
    }
}
