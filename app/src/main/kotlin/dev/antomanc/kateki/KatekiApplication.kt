package dev.antomanc.kateki

import android.app.Application
import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.health.connect.client.HealthConnectClient
import dev.antomanc.kateki.appfunctions.AppFunctionsSync
import dev.antomanc.kateki.appfunctions.KatekiAppFunctions
import dev.antomanc.kateki.core.ai.AiSetup
import dev.antomanc.kateki.core.ai.ConfiguredEstimationEngine
import dev.antomanc.kateki.core.ai.ConfiguredLabelExtractor
import dev.antomanc.kateki.core.ai.ConfiguredMealPlannerEngine
import dev.antomanc.kateki.core.ai.Language
import dev.antomanc.kateki.core.ai.MealEstimationEngine
import dev.antomanc.kateki.core.ai.MealPlannerEngine
import dev.antomanc.kateki.core.ai.NutritionLabelExtractor
import dev.antomanc.kateki.core.ai.PresetShortcut
import dev.antomanc.kateki.core.ai.agent.AgentLabelExtractor
import dev.antomanc.kateki.core.ai.agent.AgentMealEstimationEngine
import dev.antomanc.kateki.core.ai.agent.AgentMealPlannerEngine
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmClients
import dev.antomanc.kateki.core.ai.llm.llmHttpClient
import dev.antomanc.kateki.core.data.DataStoreMealPlanDraftRepository
import dev.antomanc.kateki.core.data.DataStoreSettingsRepository
import dev.antomanc.kateki.core.data.DiaryRepository
import dev.antomanc.kateki.core.data.FoodMemoryRepository
import dev.antomanc.kateki.core.data.MealPlanDraftRepository
import dev.antomanc.kateki.core.data.PresetRepository
import dev.antomanc.kateki.core.data.RoomDiaryRepository
import dev.antomanc.kateki.core.data.RoomFoodMemoryRepository
import dev.antomanc.kateki.core.data.RoomPresetRepository
import dev.antomanc.kateki.core.data.RoomWeightRepository
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.backup.BackupService
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.health.HealthConnectSink
import dev.antomanc.kateki.core.data.health.HealthConnectSteps
import dev.antomanc.kateki.core.data.health.HealthConnectWeights
import dev.antomanc.kateki.core.data.health.MirroredDiaryRepository
import dev.antomanc.kateki.core.data.health.RoomPendingHealthChanges
import dev.antomanc.kateki.core.data.health.SyncedWeightRepository
import dev.antomanc.kateki.core.data.nutrition.CachedBarcodeLookup
import dev.antomanc.kateki.core.data.nutrition.NutrientBackfill
import dev.antomanc.kateki.core.data.nutrition.NutritionCoreAsset
import dev.antomanc.kateki.core.data.photos.PhotoSweeper
import dev.antomanc.kateki.core.data.plan.PlanRepository
import dev.antomanc.kateki.core.data.plan.RoomPlanRepository
import dev.antomanc.kateki.core.data.secrets.ApiKeyStore
import dev.antomanc.kateki.core.data.secrets.EncryptedFileKeyStore
import dev.antomanc.kateki.core.data.secrets.KeystoreSecretCipher
import dev.antomanc.kateki.core.data.sync.DataStoreRemoteSyncConfigRepository
import dev.antomanc.kateki.core.data.sync.EncryptedFileSyncTokenStore
import dev.antomanc.kateki.core.data.sync.KtorRemoteSyncTransport
import dev.antomanc.kateki.core.data.sync.RemoteSyncConfigRepository
import dev.antomanc.kateki.core.data.sync.RemoteSyncEngine
import dev.antomanc.kateki.core.data.sync.SyncTokenStore
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.IdSource
import dev.antomanc.kateki.core.model.PersonalFoods
import dev.antomanc.kateki.core.model.Preset
import dev.antomanc.kateki.core.model.TimeSeededIds
import dev.antomanc.kateki.core.nutrition.NutritionCore
import dev.antomanc.kateki.core.nutrition.off.OpenFoodFacts
import dev.antomanc.kateki.estimation.MealEstimator
import dev.antomanc.kateki.estimation.WorkManagerQueueScheduler
import dev.antomanc.kateki.platform.ContentPhotoReader
import dev.antomanc.kateki.platform.MealPhotoStore
import dev.antomanc.kateki.sync.RemoteSyncWorker
import dev.antomanc.kateki.updates.UpdateCenter
import dev.antomanc.kateki.widget.TodayWidget
import dev.antomanc.kateki.widget.publishWidgetPreview
import dev.antomanc.kateki.widget.todayWidgetStates
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.time.Clock
import java.util.Locale

/**
 * Manual dependency graph. Meals, presets and learned portions live in Room, preferences in
 * DataStore, API keys encrypted with a Keystore key. Estimation runs the agent on whichever
 * provider the user configured (SPEC §5.1); without one, meals fail with a pointer to settings.
 */
class AppGraph(
    private val context: Context,
    val language: Language,
    val clock: Clock = Clock.systemDefaultZone(),
) {
    private val preferences =
        DataStoreSettingsRepository.create(
            File(context.filesDir, "datastore/${DataStoreSettingsRepository.FILE_NAME}"),
            context.resources.configuration.locales[0]
                .country,
        )
    val settings: SettingsRepository = preferences
    val steps = HealthConnectSteps({ HealthConnectClient.getOrCreate(context) }, clock)

    /** Today's and future days' meal plans, in their own preferences file: on this device only, outside backups. */
    val mealPlanDrafts: MealPlanDraftRepository =
        DataStoreMealPlanDraftRepository.create(File(context.filesDir, "datastore/${DataStoreMealPlanDraftRepository.FILE_NAME}"), clock)

    /** Upgrading from schema 2 turns the targets kept in the preferences into the first plan. */
    private val database = KatekiDatabase.open(context, preferences::legacyTargets)
    val ids: IdSource = TimeSeededIds(clock)
    val presets: PresetRepository = RoomPresetRepository(database, clock)
    val foodMemory: FoodMemoryRepository = RoomFoodMemoryRepository(database, clock)
    val initialSettings = DataStoreSettingsRepository.DEFAULTS

    internal val updates = UpdateCenter(context)

    /** Work that outlives a screen, such as mirroring meals to Health Connect. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Health Connect changes that failed while it was unavailable, retried when the app comes back. */
    private val pendingHealth = RoomPendingHealthChanges(database)
    private val mirroredDiary =
        MirroredDiaryRepository(
            diary = RoomDiaryRepository(database, clock),
            sink = HealthConnectSink({ HealthConnectClient.getOrCreate(context) }, clock),
            settings = settings,
            scope = appScope,
            pending = pendingHealth,
            clock = clock,
        )
    val diary: DiaryRepository = mirroredDiary
    val plan: PlanRepository = RoomPlanRepository(database)
    val weights =
        SyncedWeightRepository(
            local = RoomWeightRepository(database, clock),
            health = HealthConnectWeights({ HealthConnectClient.getOrCreate(context) }, clock, context.packageName),
            settings = settings,
            scope = appScope,
            clock = clock,
            pending = pendingHealth,
        )

    /**
     * Brings Health Connect in line with what changed while it was unavailable, then reads new
     * weigh-ins back; the activity calls it each time it comes to the foreground.
     */
    suspend fun syncHealthConnect() {
        mirroredDiary.retryPending()
        weights.sync()
    }

    val apiKeys: ApiKeyStore = EncryptedFileKeyStore(File(context.noBackupFilesDir, "secrets"), KeystoreSecretCipher())
    val syncTokens: SyncTokenStore =
        EncryptedFileSyncTokenStore(File(context.noBackupFilesDir, "secrets/sync.token"), KeystoreSecretCipher())
    val remoteSyncConfig: RemoteSyncConfigRepository =
        DataStoreRemoteSyncConfigRepository.create(File(context.filesDir, "datastore/${DataStoreRemoteSyncConfigRepository.FILE_NAME}"))
    private val http = llmHttpClient(OkHttp.create())

    /** Optional self-hosted MCP snapshot + inbox sync engine (off by default). */
    val remoteSync =
        RemoteSyncEngine(
            database = database,
            settings = settings,
            syncConfig = remoteSyncConfig,
            tokenStore = syncTokens,
            transport = KtorRemoteSyncTransport(http),
            ids = ids,
            clock = clock,
            onHealthChanged = ::syncHealthConnect,
        )

    /** Pulls pending MCP commands and uploads a fresh snapshot when Agent Sync is enabled. */
    suspend fun syncRemote() {
        remoteSync.syncNow()
    }

    /** Barcode lookups (cached in Room for offline reuse) and branded search. */
    val openFoodFacts = OpenFoodFacts(OpenFoodFacts.httpClient(OkHttp.create(), userAgent = offUserAgent(context)))
    val barcodes =
        CachedBarcodeLookup(openFoodFacts, database, clock)
    val nutrition: NutritionCore = NutritionCore({ NutritionCoreAsset.path(context) })

    /** Nutrients for rows from before they existed; Health Connect gets the meals that gained some. */
    private val nutrientBackfill = NutrientBackfill(database, nutrition)
    private val nutrientBackfillStamp = File(context.noBackupFilesDir, "nutrient_backfill.stamp")

    private suspend fun backfillNutrients() {
        val key = versionCode(context).toString()
        val stamped =
            if (nutrientBackfillStamp.isFile) {
                try {
                    nutrientBackfillStamp.readText()
                } catch (_: java.io.IOException) {
                    null
                }
            } else {
                null
            }
        if (stamped == key) return
        mirroredDiary.rewrite(nutrientBackfill.run())
        try {
            nutrientBackfillStamp.writeText(key)
        } catch (_: java.io.IOException) {
            // Best-effort stamp; backfill is idempotent if re-run.
        }
    }

    private val personal =
        object : PersonalFoods {
            override suspend fun memories(limit: Int): List<FoodMemory> = foodMemory.top(limit)

            override suspend fun presets(): List<Preset> = presets.presets.first()
        }
    private val photos = ContentPhotoReader(context.contentResolver)
    private val photoDirectory = File(context.filesDir, "meal_photos")
    val photoStore = MealPhotoStore(photoDirectory)

    /** Removes photos no meal or usual uses any more, so deleted meals do not keep their space. */
    private val photoSweeper = PhotoSweeper(database, photoDirectory, clock)

    /** The whole notebook as one zip, out and back in; keys stay out. */
    val backup =
        BackupService(
            database,
            settings,
            photoDirectory,
            appVersion(context),
            clock,
            afterRestore = ::backfillNutrients,
            aroundRestore = remoteSync::runExclusiveRestore,
        )

    /** The provider adapter for a configuration; settings also use it to list models and check the key. */
    fun llmClient(setup: AiSetup): LlmClient = LlmClients.create(setup.config, setup.apiKey, http)

    /** The provider the user chose, with its key; read on every call so a change in settings applies at once. */
    private suspend fun aiSetup(): AiSetup? =
        settings.settings
            .first()
            .ai
            ?.let { AiSetup(it, apiKeys.read(it.provider)) }

    val engine: MealEstimationEngine =
        ConfiguredEstimationEngine(
            setup = ::aiSetup,
            presets = PresetShortcut(personal, ids),
            build = { setup ->
                AgentMealEstimationEngine(
                    llm = llmClient(setup),
                    foods = nutrition,
                    personal = personal,
                    ids = ids,
                    language = language,
                    photos = photos,
                    branded = openFoodFacts,
                    fastLlm = LlmClients.createFast(setup.config, setup.apiKey, http),
                )
            },
        )

    /** Plans a meal before it is eaten, on the same provider and models as the estimate. */
    val mealPlanner: MealPlannerEngine =
        ConfiguredMealPlannerEngine(
            setup = ::aiSetup,
            build = { setup ->
                AgentMealPlannerEngine(
                    llm = llmClient(setup),
                    foods = nutrition,
                    personal = personal,
                    ids = ids,
                    language = language,
                    photos = photos,
                    branded = openFoodFacts,
                    fastLlm = LlmClients.createFast(setup.config, setup.apiKey, http),
                )
            },
        )

    /** Reads a pack's nutrition label for a barcode Open Food Facts does not know. */
    val labels: NutritionLabelExtractor =
        ConfiguredLabelExtractor(
            setup = ::aiSetup,
            build = { setup -> AgentLabelExtractor(llmClient(setup), language, photos) },
        )

    /** Estimates for the day screen and the offline queue; one instance knows what is in flight. */
    val estimator = MealEstimator(diary, settings, engine, WorkManagerQueueScheduler(context))

    /** Local Android AppFunctions handler for on-device assistants (Android 16+, opt-in). */
    val appFunctions = KatekiAppFunctions(diary, plan, settings, estimator, ids, clock, appScope)

    /** Today's numbers for the home screen widget, live. */
    val widgetStates = todayWidgetStates(diary, settings, plan, clock)

    /**
     * Work for app start: meals cut off by a killed process go back in the queue, unused
     * photos are deleted, and the widget follows every change to today. Weigh-ins are read
     * from Health Connect when a screen opens, since it refuses reads from the background.
     */
    fun start() {
        appScope.launch { updates.start() }
        appScope.launch { estimator.recoverInterrupted() }
        appScope.launch { backfillNutrients() }
        appScope.launch { photoSweeper.sweep() }
        appScope.launch { barcodes.prune() }
        appScope.launch { widgetStates.drop(1).collectLatest { TodayWidget().updateAll(context) } }
        appScope.launch { publishWidgetPreview(context, versionCode(context)) }
        appScope.launch {
            settings.settings
                .map { it.appFunctions }
                .distinctUntilChanged()
                .collectLatest { enabled -> AppFunctionsSync.sync(context, enabled) }
        }
        appScope.launch {
            remoteSyncConfig.config
                .map { it.isReady }
                .distinctUntilChanged()
                .collectLatest { ready -> RemoteSyncWorker.schedule(context, ready) }
        }
        appScope.launch {
            remoteSync.observeLocalMutations().collectLatest {
                delay(REMOTE_SYNC_DEBOUNCE_MS)
                remoteSync.syncNow()
            }
        }
    }

    companion object {
        private const val REMOTE_SYNC_DEBOUNCE_MS = 4_000L

        fun languageFor(locale: Locale): Language =
            when (locale.language) {
                "it" -> Language.IT
                "es" -> Language.ES
                "fr" -> Language.FR
                "de" -> Language.DE
                "pt" -> Language.PT_BR
                else -> Language.EN
            }

        private fun versionCode(context: Context): Long = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

        /** `Kateki/<version> (Android; <contact>)`, the contact only when the build was given one. */
        private fun offUserAgent(context: Context): String {
            val details = listOf("Android", BuildConfig.OFF_CONTACT).filter { it.isNotBlank() }.joinToString("; ")
            return "Kateki/${appVersion(context)} ($details)"
        }

        private fun appVersion(context: Context): String =
            context.packageManager
                .getPackageInfo(
                    context.packageName,
                    0,
                ).versionName
                .orEmpty()
    }
}

class KatekiApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this, AppGraph.languageFor(resources.configuration.locales[0]))
        graph.start()
    }
}
