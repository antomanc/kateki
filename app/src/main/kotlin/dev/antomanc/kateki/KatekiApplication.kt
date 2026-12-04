package dev.antomanc.kateki

import android.app.Application
import android.content.Context
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.ai.fake.FakeMealEstimationEngine
import dev.antomanc.kateki.core.data.DataStoreSettingsRepository
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.FoodMemoryRepository
import dev.antomanc.kateki.core.data.PresetRepository
import dev.antomanc.kateki.core.data.RoomDiaryRepository
import dev.antomanc.kateki.core.data.RoomFoodMemoryRepository
import dev.antomanc.kateki.core.data.RoomPresetRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.TimeSeededIds
import java.io.File
import java.time.Clock
import java.util.Locale

/**
 * Manual dependency graph. Meals, presets and learned portions live in Room, preferences in
 * DataStore. Estimation is still the Milestone 0 fake engine until the BYOK agent (Milestone 2).
 */
class AppGraph(
    context: Context,
    language: Language,
    val clock: Clock = Clock.systemDefaultZone(),
) {
    private val database = KatekiDatabase.open(context)
    val ids: IdSource = TimeSeededIds(clock)
    val diary: DiaryRepository = RoomDiaryRepository(database, clock)
    val presets: PresetRepository = RoomPresetRepository(database, clock)
    val foodMemory: FoodMemoryRepository = RoomFoodMemoryRepository(database, clock)
    val settings: SettingsRepository =
        DataStoreSettingsRepository.create(File(context.filesDir, "datastore/${DataStoreSettingsRepository.FILE_NAME}"))
    val initialSettings = DataStoreSettingsRepository.DEFAULTS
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
        graph = AppGraph(this, AppGraph.languageFor(resources.configuration.locales[0]))
    }
}
