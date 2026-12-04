package dev.antomanc.kateki

import android.app.Application
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.ai.fake.DemoDay
import dev.antomanc.kateki.core.ai.fake.FakeMealEstimationEngine
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.InMemoryDiaryRepository
import dev.antomanc.kateki.core.data.InMemoryPresetRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.PresetRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.SequentialIds
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import java.time.Clock
import java.time.LocalDate
import java.util.Locale

/** Manual dependency graph. Milestone 0 keeps everything in memory, seeded with a demo day. */
class AppGraph(
    language: Language,
    val clock: Clock = Clock.systemDefaultZone(),
) {
    val ids: IdSource = SequentialIds()
    val initialSettings =
        UserSettings(
            theme = ThemePreference.SYSTEM,
            diet = DietPreferences(DietaryProfile.VEGAN),
            targets = Targets.DEFAULT,
        )
    val diary: DiaryRepository = InMemoryDiaryRepository(mapOf(LocalDate.now(clock) to DemoDay.meals(language, ids)))
    val presets: PresetRepository = InMemoryPresetRepository(DemoDay.presets(language, ids))
    val settings: SettingsRepository = InMemorySettingsRepository(initialSettings)
    val engine: MealEstimationEngine = FakeMealEstimationEngine(language, ids)

    companion object {
        fun languageFor(locale: Locale): Language = if (locale.language == "it") Language.IT else Language.EN
    }
}

class KatekiApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(AppGraph.languageFor(resources.configuration.locales[0]))
    }
}
