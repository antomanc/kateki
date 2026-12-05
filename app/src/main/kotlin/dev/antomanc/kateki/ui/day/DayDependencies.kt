package dev.antomanc.kateki.ui.day

import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.data.DailyTargetRepository
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.FoodMemoryRepository
import dev.antomanc.kateki.core.data.PresetRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.WeightRepository
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.nutrition.off.BarcodeLookup
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.platform.Dictation
import dev.antomanc.kateki.platform.MealPhotos

/** Storage and nutrition lookup dependencies for [DayViewModel]. */
class DayRepositories(
    val diary: DiaryRepository,
    val presets: PresetRepository,
    val settings: SettingsRepository,
    val foodMemory: FoodMemoryRepository,
    val foods: FoodSearch,
    val dailyTargets: DailyTargetRepository =
        dev.antomanc.kateki.core.data
            .InMemoryDailyTargetRepository(),
    val weights: WeightRepository =
        dev.antomanc.kateki.core.data
            .InMemoryWeightRepository(),
)

/** Estimation, dictation, barcode and photo services for [DayViewModel]. */
class DayServices(
    val engine: MealEstimationEngine,
    val estimator: MealEstimator,
    val dictation: Dictation,
    val barcodes: BarcodeLookup,
    val photos: MealPhotos,
)
