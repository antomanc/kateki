package dev.antomanc.kateki.core.data.nutrition

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NutritionCoreAssetTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var asset = ByteArray(40_000) { (it % 251).toByte() }
    private var opens = 0

    private fun install() =
        NutritionCoreAsset.install(folder.root) {
            opens++
            asset.inputStream()
        }

    @Test
    fun `the asset is copied once, kept while unchanged, and copied again when an update changes it`() {
        assertThat(install().readBytes()).isEqualTo(asset)
        assertThat(opens).isEqualTo(2)

        val installed = install()
        // Unchanged: the asset is streamed once for its stamp and the copy is left alone.
        assertThat(opens).isEqualTo(3)
        assertThat(installed.readBytes()).isEqualTo(asset)

        asset = asset.copyOf().also { it[123] = 7 }
        assertThat(install().readBytes()).isEqualTo(asset)
    }

    @Test
    fun `a copy that is gone or cut short is installed again`() {
        val target = install()
        target.writeBytes(asset.copyOf(10))
        assertThat(install().readBytes()).isEqualTo(asset)

        target.delete()
        assertThat(install().readBytes()).isEqualTo(asset)
    }
}
