package dev.antomanc.kateki.ui.screenshots

import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.NutrientPanel
import dev.antomanc.kateki.core.model.NutrientReport
import dev.antomanc.kateki.core.model.Supplement
import dev.antomanc.kateki.ui.app.KatekiTab
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.DayOfWeek

private const val COMPACT = "it-w360dp-h800dp-xxhdpi"
private const val UNFOLDED = "it-w720dp-h840dp-xhdpi"

/** Goldens of the weekly nutrient panel, its sheet and the supplements in settings. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NutrientScreenshotTest : ScreenshotHarness() {
    /** Five days of the demo diary, with a daily vitamin D and a weekly B12. */
    private val nutrientReport by lazy {
        NutrientPanel.report(
            (1L..5L).associate { today.minusDays(it) to demo },
            listOf(
                Supplement(1, "D3", mapOf(Nutrient.VITAMIN_D to 25.0), since = today.minusDays(30)),
                Supplement(2, "B12", mapOf(Nutrient.VITAMIN_B12 to 1000.0), setOf(DayOfWeek.MONDAY), today.minusDays(30)),
            ),
            demoPlanSettings.profile,
            DietaryProfile.VEGAN,
            today,
        )
    }

    private val nutrientTrend by lazy { trend.copy(nutrients = nutrientReport) }

    @Test
    @Config(qualifiers = COMPACT)
    fun trendNutrientsWashi() =
        capture(
            "trend_nutrients_360",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            scrollTo = "Copia per il tuo coach AI",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun trendNutrientsSumi() =
        capture(
            "trend_nutrients_360",
            dark = true,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            scrollTo = "Copia per il tuo coach AI",
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun trendNutrients720Washi() =
        capture(
            "trend_nutrients_720",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            scrollTo = "Copia per il tuo coach AI",
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun trendNutrients720Sumi() =
        capture(
            "trend_nutrients_720",
            dark = true,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            scrollTo = "Copia per il tuo coach AI",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun trendWaitingWashi() =
        capture(
            "trend_nutrients_waiting_360",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = trend.copy(nutrients = NutrientReport(days = 1, statuses = emptyList())),
            scrollTo = "Nutrienti",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun nutrientSheetWashi() =
        capture(
            "nutrient_sheet_360",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            clickTag = "trend_nutrients_all",
            scrollToClick = true,
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun nutrientSheetSumi() =
        capture(
            "nutrient_sheet_360",
            dark = true,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            clickTag = "trend_nutrients_all",
            scrollToClick = true,
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun nutrientSheet720Washi() =
        capture(
            "nutrient_sheet_720",
            dark = false,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            clickTag = "trend_nutrients_all",
            scrollToClick = true,
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun nutrientSheet720Sumi() =
        capture(
            "nutrient_sheet_720",
            dark = true,
            state(),
            tab = KatekiTab.TREND,
            trend = nutrientTrend,
            clickTag = "trend_nutrients_all",
            scrollToClick = true,
        )

    private fun supplementsState() =
        state {
            copy(
                settings =
                    settings.copy(
                        supplements =
                            listOf(
                                Supplement(
                                    1,
                                    "Vitamina D3",
                                    mapOf(Nutrient.VITAMIN_D to 25.0),
                                    setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY),
                                    today,
                                ),
                            ),
                    ),
            )
        }

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsSupplementsWashi() =
        capture(
            "settings_supplements_360",
            dark = false,
            supplementsState(),
            tab = KatekiTab.SETTINGS,
            openHubTag = "settings_hub_diet",
            clickTag = "supplement_add",
            scrollToClick = true,
            scrollTo = "Annulla",
        )

    @Test
    @Config(qualifiers = COMPACT)
    fun settingsSupplementsSumi() =
        capture(
            "settings_supplements_360",
            dark = true,
            supplementsState(),
            tab = KatekiTab.SETTINGS,
            openHubTag = "settings_hub_diet",
            clickTag = "supplement_add",
            scrollToClick = true,
            scrollTo = "Annulla",
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun settingsSupplements720Washi() =
        capture(
            "settings_supplements_720",
            dark = false,
            supplementsState(),
            tab = KatekiTab.SETTINGS,
            openHubTag = "settings_hub_diet",
            clickTag = "supplement_add",
            scrollToClick = true,
            scrollTo = "Annulla",
        )

    @Test
    @Config(qualifiers = UNFOLDED)
    fun settingsSupplements720Sumi() =
        capture(
            "settings_supplements_720",
            dark = true,
            supplementsState(),
            tab = KatekiTab.SETTINGS,
            openHubTag = "settings_hub_diet",
            clickTag = "supplement_add",
            scrollToClick = true,
            scrollTo = "Annulla",
        )
}
