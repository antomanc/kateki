package dev.antomanc.kateki

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PersistableBundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.platform.ContentDocuments
import dev.antomanc.kateki.platform.QuickLogLaunch
import dev.antomanc.kateki.platform.ShareLaunch
import dev.antomanc.kateki.platform.SpeechDictation
import dev.antomanc.kateki.ui.app.KatekiApp
import dev.antomanc.kateki.ui.app.KatekiTab
import dev.antomanc.kateki.ui.app.PlanTab
import dev.antomanc.kateki.ui.app.SettingsTab
import dev.antomanc.kateki.ui.camera.CameraSheetContent
import dev.antomanc.kateki.ui.diary.BarcodeScanState
import dev.antomanc.kateki.ui.diary.DayOverlay
import dev.antomanc.kateki.ui.diary.DayRepositories
import dev.antomanc.kateki.ui.diary.DayServices
import dev.antomanc.kateki.ui.diary.DayUiState
import dev.antomanc.kateki.ui.diary.DayViewModel
import dev.antomanc.kateki.ui.plan.PlanRepositories
import dev.antomanc.kateki.ui.plan.PlanViewModel
import dev.antomanc.kateki.ui.settings.AiSection
import dev.antomanc.kateki.ui.settings.AiSettingsViewModel
import dev.antomanc.kateki.ui.settings.BackupSection
import dev.antomanc.kateki.ui.settings.BackupViewModel
import dev.antomanc.kateki.ui.settings.ReleaseSection
import dev.antomanc.kateki.ui.settings.RemoteSyncSection
import dev.antomanc.kateki.ui.settings.RemoteSyncViewModel
import dev.antomanc.kateki.ui.settings.SettingsSlots
import dev.antomanc.kateki.ui.settings.SettingsViewModel
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.trend.TrendViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: DayViewModel by viewModels {
        viewModelFactory {
            initializer {
                val graph = (application as KatekiApplication).graph
                DayViewModel(
                    repos =
                        DayRepositories(
                            diary = graph.diary,
                            presets = graph.presets,
                            settings = graph.settings,
                            foodMemory = graph.foodMemory,
                            plan = graph.plan,
                            catalog = graph.nutrition,
                            search = graph.nutrition,
                            planDrafts = graph.mealPlanDrafts,
                        ),
                    services =
                        DayServices(
                            engine = graph.engine,
                            estimator = graph.estimator,
                            dictation = SpeechDictation(applicationContext),
                            remoteSync = graph.remoteSync,
                            barcodes = graph.barcodes,
                            labels = graph.labels,
                            productCache = graph.barcodes,
                            photos = graph.photoStore,
                            background = graph.appScope,
                            // The application's resolver: the share's read grant belongs to the app, not this activity instance.
                            sharedPhotos = { uri -> graph.photoStore.import(applicationContext.contentResolver, Uri.parse(uri)) },
                            planner = graph.mealPlanner,
                        ),
                    ids = graph.ids,
                    clock = graph.clock,
                    language = graph.language,
                    initialSettings = graph.initialSettings,
                )
            }
        }
    }

    private val trend: TrendViewModel by viewModels {
        viewModelFactory {
            initializer {
                val graph = (application as KatekiApplication).graph
                val app = applicationContext
                val clipboard = app.getSystemService(ClipboardManager::class.java)
                TrendViewModel(
                    planRepositories(graph),
                    graph.ids,
                    graph.clock,
                    graph.weights::sync,
                    kotlinx.coroutines.Dispatchers.Default,
                ) { text ->
                    // Health data: Android confirms the copy but hides the preview.
                    val clip = ClipData.newPlainText(app.getString(R.string.trend_coach_clip_label), text)
                    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                    clipboard.setPrimaryClip(clip)
                }
            }
        }
    }

    private val plan: PlanViewModel by viewModels {
        viewModelFactory {
            initializer {
                val graph = (application as KatekiApplication).graph
                PlanViewModel(planRepositories(graph), graph.ids, graph.clock, kotlinx.coroutines.Dispatchers.Default)
            }
        }
    }

    private fun planRepositories(graph: AppGraph) =
        PlanRepositories(
            graph.settings,
            graph.plan,
            graph.weights,
            graph.diary,
            graph.steps.daily,
        )

    private val settings: SettingsViewModel by viewModels {
        viewModelFactory {
            initializer {
                val graph = (application as KatekiApplication).graph
                SettingsViewModel(graph.settings, graph.presets, graph.foodMemory, graph.initialSettings, graph.ids, graph.clock)
            }
        }
    }

    /** The open tab; saved with the activity, and a launcher shortcut always lands on the diary. */
    private var tab by mutableStateOf(KatekiTab.DIARY)

    private val aiSettings: AiSettingsViewModel by viewModels {
        viewModelFactory {
            initializer {
                val graph = (application as KatekiApplication).graph
                AiSettingsViewModel(graph.settings, graph.apiKeys, graph::llmClient)
            }
        }
    }

    private val backup: BackupViewModel by viewModels {
        viewModelFactory {
            initializer {
                val graph = (application as KatekiApplication).graph
                BackupViewModel(graph.backup, ContentDocuments(contentResolver), graph.clock)
            }
        }
    }

    private val remoteSync: RemoteSyncViewModel by viewModels {
        viewModelFactory {
            initializer {
                val graph = (application as KatekiApplication).graph
                RemoteSyncViewModel(graph.remoteSyncConfig, graph.syncTokens, graph.remoteSync, graph.settings)
            }
        }
    }

    @Composable
    private fun activeTrendState(): dev.antomanc.kateki.ui.trend.TrendUiState =
        if (tab == KatekiTab.TREND) {
            trend.state.collectAsStateWithLifecycle().value
        } else {
            dev.antomanc.kateki.ui.trend.TrendUiState(
                java.time.LocalDate.now((application as KatekiApplication).graph.clock),
            )
        }

    @Composable
    private fun activeSettingsState(
        current: dev.antomanc.kateki.core.model.UserSettings,
    ): dev.antomanc.kateki.ui.settings.SettingsUiState =
        if (tab == KatekiTab.SETTINGS) {
            settings.state.collectAsStateWithLifecycle().value
        } else {
            dev.antomanc.kateki.ui.settings
                .SettingsUiState(settings = current)
        }

    /** Health Connect refuses reads from the background, so weigh-ins and optional MCP sync run on resume. */
    private fun syncWeightsOnResume() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val graph = (application as KatekiApplication).graph
                launch { graph.syncHealthConnect() }
                launch { graph.steps.whileResumed(graph.settings) }
                launch { graph.remoteSync.whileResumed() }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        keepSplashUntilLoaded()
        QuickLogLaunch.publishShortcuts(this)
        savedInstanceState?.getString(TAB_KEY)?.let { saved -> KatekiTab.entries.firstOrNull { it.name == saved }?.let { tab = it } }
        if (savedInstanceState == null) launchedWith(intent)
        addOnNewIntentListener(::launchedWith)
        syncWeightsOnResume()
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val dark =
                when (state.settings.theme) {
                    ThemePreference.SYSTEM -> isSystemInDarkTheme()
                    ThemePreference.WASHI -> false
                    ThemePreference.SUMI -> true
                }
            EdgeToEdgeBars(dark)
            val updates = (application as KatekiApplication).graph.updates
            val updateState by updates.state.collectAsStateWithLifecycle()
            val planState by plan.state.collectAsStateWithLifecycle()
            val trendState = activeTrendState()
            val settingsState = activeSettingsState(state.settings)
            KatekiTheme(dark = dark) {
                KatekiApp(
                    tab = tab,
                    onTabSelect = { tab = it },
                    day = state,
                    dayActions = viewModel,
                    trend = trendState,
                    trendActions = trend,
                    plan = PlanTab(planState, plan),
                    settings =
                        SettingsTab(
                            state = settingsState,
                            actions = settings,
                            slots =
                                SettingsSlots(
                                    ai = {
                                        val ai by aiSettings.state.collectAsStateWithLifecycle()
                                        AiSection(ai, aiSettings)
                                    },
                                    pendingUpdate = updateState.visible != null,
                                    release = { ReleaseSection(updates, updateState) },
                                    backup = {
                                        val backupState by backup.state.collectAsStateWithLifecycle()
                                        BackupSection(backupState, backup)
                                    },
                                    remoteSync = {
                                        val syncState by remoteSync.state.collectAsStateWithLifecycle()
                                        RemoteSyncSection(syncState, remoteSync)
                                    },
                                ),
                        ),
                    camera = { DayCamera(state) },
                )
            }
        }
    }

    /** The diary's camera sheet, wired to the day's scan state. */
    @Composable
    private fun DayCamera(state: DayUiState) {
        CameraSheetContent(
            scanState = (state.overlay as? DayOverlay.Camera)?.scanState ?: BarcodeScanState.Scanning,
            photos = (application as KatekiApplication).graph.photoStore,
            onBarcode = viewModel::onBarcode,
            onPhoto = viewModel::onPhotoTaken,
            onLabelPhoto = viewModel::onLabelPhotoTaken,
            onScanLabel = viewModel::onScanLabel,
            onKeepScanning = viewModel::onKeepScanning,
            onPhotoError = viewModel::onPhotoFailed,
        )
    }

    /** Status and navigation bar icons follow the app theme, not the system one. */
    @Composable
    private fun EdgeToEdgeBars(dark: Boolean) {
        DisposableEffect(dark) {
            val style =
                if (dark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            onDispose {}
        }
    }

    private fun launchedWith(intent: Intent) {
        quickLog(intent)
        shared(intent)
    }

    /** A launcher shortcut or the widget asked to start logging right away. */
    private fun quickLog(intent: Intent) {
        val request = QuickLogLaunch.parse(intent) ?: return
        QuickLogLaunch.reportUsed(this, request)
        tab = KatekiTab.DIARY
        viewModel.onQuickLog(request)
    }

    /**
     * Another app shared a photo or words: the day's ViewModel copies the picture in (it outlives
     * a rotation, this activity does not), then both wait in the dock for the user to send. Each
     * delivery is handled once: a recreated activity does not see its intent again.
     */
    private fun shared(intent: Intent) {
        val shared = ShareLaunch.parse(intent) ?: return
        tab = KatekiTab.DIARY
        viewModel.onShared(shared.text, shared.imageUri?.toString())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(TAB_KEY, tab.name)
    }

    private companion object {
        const val TAB_KEY = "tab"
    }

    /**
     * Holds the system splash screen until the saved settings and the day are read, so the
     * first frame already has the chosen theme and the real numbers.
     */
    private fun keepSplashUntilLoaded() {
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (!viewModel.state.value.isLoaded) return false
                    content.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
            },
        )
    }
}
