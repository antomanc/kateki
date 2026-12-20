package dev.antomanc.kateki.ui.diary

import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.ai.MealPlannerEngine
import dev.antomanc.kateki.core.ai.NutritionLabelExtractor
import dev.antomanc.kateki.core.ai.fake.FakeMealPlannerEngine
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.FoodMemoryRepository
import dev.antomanc.kateki.core.data.InMemoryMealPlanDraftRepository
import dev.antomanc.kateki.core.data.MealPlanDraftRepository
import dev.antomanc.kateki.core.data.PresetRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.plan.InMemoryPlanRepository
import dev.antomanc.kateki.core.data.plan.PlanRepository
import dev.antomanc.kateki.core.model.FoodSearch
import dev.antomanc.kateki.core.model.MacroCatalog
import dev.antomanc.kateki.core.model.TimeSeededIds
import dev.antomanc.kateki.core.nutrition.off.BarcodeLookup
import dev.antomanc.kateki.core.nutrition.off.ProductCache
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.platform.Dictation
import dev.antomanc.kateki.platform.MealPhotos
import dev.antomanc.kateki.platform.SharedPhotoImport
import kotlinx.coroutines.CoroutineScope
import java.io.IOException
import java.time.Clock

/** Storage and nutrition lookup dependencies for [DayViewModel]. */
class DayRepositories(
    val diary: DiaryRepository,
    val presets: PresetRepository,
    val settings: SettingsRepository,
    val foodMemory: FoodMemoryRepository,
    val plan: PlanRepository = InMemoryPlanRepository(),
    /** The nutrition core's staples the macro closer offers; none by default. */
    val catalog: MacroCatalog = MacroCatalog { _, _ -> emptyList() },
    /** Today's meal plan, kept across closing the planner; in memory by default. */
    val planDrafts: MealPlanDraftRepository = InMemoryMealPlanDraftRepository(),
    val search: FoodSearch? = null,
)

/** Estimation, planning, dictation, barcode, label and photo services for [DayViewModel]. */
class DayServices(
    val engine: MealEstimationEngine,
    val estimator: MealEstimator,
    val dictation: Dictation,
    val barcodes: BarcodeLookup,
    /** Reads a nutrition label for a barcode [barcodes] does not know. */
    val labels: NutritionLabelExtractor,
    /** Where a product read from its label is kept, so [barcodes] finds it next time. */
    val productCache: ProductCache,
    val photos: MealPhotos,
    /** Outlives the screen: what a closing screen still has to save runs here. */
    val background: CoroutineScope,
    /** Copies a picture shared from another app; none can be shared by default. */
    val sharedPhotos: SharedPhotoImport = SharedPhotoImport { throw IOException("Nothing can be shared here") },
    /** Plans a meal before it is eaten; the offline fake by default. */
    val planner: MealPlannerEngine = FakeMealPlannerEngine(Language.IT, TimeSeededIds(Clock.systemUTC())),
    val remoteSync: dev.antomanc.kateki.core.data.sync.RemoteSyncEngine? = null,
)
