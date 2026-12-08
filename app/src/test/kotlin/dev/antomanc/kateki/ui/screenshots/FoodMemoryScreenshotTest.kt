package dev.antomanc.kateki.ui.screenshots

import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.WeightState
import dev.antomanc.kateki.ui.app.KatekiTab
import kotlinx.collections.immutable.persistentListOf
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val COMPACT = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED = "it-w720dp-h840dp-xhdpi"

/** The learned portions in settings, at rest and with one being edited. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoodMemoryScreenshotTest : ScreenshotHarness() {
    private val memories =
        persistentListOf(
            memory("usda_169756", "Riso basmati", 80.0, WeightState.RAW, corrections = 6),
            memory("usda_171413", "Olio extravergine d'oliva", 8.0, WeightState.AS_SERVED, corrections = 5),
            memory("cur_tofu_plain", "Tofu al naturale", 150.0, WeightState.AS_SERVED, corrections = 3),
            memory("off_8000000000001", "Yogurt di soia bianco", 125.0, WeightState.AS_SERVED, corrections = 0),
        )

    private fun memory(
        key: String,
        name: String,
        grams: Double,
        state: WeightState,
        corrections: Int,
    ) = FoodMemory(key, name, grams, state, key, Nutrients(100.0, 5.0, 10.0, 2.0), corrections, updatedMs = 0)

    private fun captureMemories(
        name: String,
        dark: Boolean,
        editing: Boolean = false,
    ) = capture(
        name,
        dark,
        state(),
        tab = KatekiTab.SETTINGS,
        memories = memories,
        clickTag = if (editing) "memory_edit_cur_tofu_plain" else null,
        scrollToClick = editing,
        scrollTo = "Backup",
    )

    @Test
    @Config(qualifiers = COMPACT)
    fun memoriesWashi() = captureMemories("settings_memory_360", dark = false)

    @Test
    @Config(qualifiers = COMPACT)
    fun memoriesSumi() = captureMemories("settings_memory_360", dark = true)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun memories720Washi() = captureMemories("settings_memory_720", dark = false)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun memories720Sumi() = captureMemories("settings_memory_720", dark = true)

    @Test
    @Config(qualifiers = COMPACT)
    fun editingWashi() = captureMemories("settings_memory_edit_360", dark = false, editing = true)

    @Test
    @Config(qualifiers = COMPACT)
    fun editingSumi() = captureMemories("settings_memory_edit_360", dark = true, editing = true)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun editing720Washi() = captureMemories("settings_memory_edit_720", dark = false, editing = true)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun editing720Sumi() = captureMemories("settings_memory_edit_720", dark = true, editing = true)
}
