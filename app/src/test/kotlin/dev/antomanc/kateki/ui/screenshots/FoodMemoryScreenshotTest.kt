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

/** Saved products in settings, collapsed by default and expanded inline. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoodMemoryScreenshotTest : ScreenshotHarness() {
    private val memories =
        persistentListOf(
            product("off_8000000000001", "Yogurt di soia bianco", Nutrients(54.0, 4.0, 2.3, 2.6)),
            product("off_8000000000002", "Bevanda di soia senza zuccheri", Nutrients(33.0, 3.3, 0.0, 1.8)),
            product("off_8000000000003", "Tofu al naturale · Conad", Nutrients(150.0, 15.0, 1.2, 9.0)),
            product("off_8000000000004", "Pane integrale a fette", Nutrients(248.0, 9.2, 43.0, 3.1)),
        )

    private fun product(
        key: String,
        name: String,
        per100g: Nutrients,
    ) = FoodMemory(key, name, 100.0, WeightState.AS_SERVED, key, per100g, correctionCount = 0, updatedMs = 0)

    private fun captureMemories(
        name: String,
        dark: Boolean,
        expanded: Boolean = false,
    ) = capture(
        name,
        dark,
        state(),
        tab = KatekiTab.SETTINGS,
        memories = memories,
        openHubTag = "settings_hub_pantry",
        clickTag = if (expanded) "saved_products_toggle" else null,
        scrollToClick = expanded,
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
    fun expandedWashi() = captureMemories("settings_memory_expanded_360", dark = false, expanded = true)

    @Test
    @Config(qualifiers = COMPACT)
    fun expandedSumi() = captureMemories("settings_memory_expanded_360", dark = true, expanded = true)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun expanded720Washi() = captureMemories("settings_memory_expanded_720", dark = false, expanded = true)

    @Test
    @Config(qualifiers = UNFOLDED)
    fun expanded720Sumi() = captureMemories("settings_memory_expanded_720", dark = true, expanded = true)
}
