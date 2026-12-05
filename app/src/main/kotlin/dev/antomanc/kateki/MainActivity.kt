package dev.antomanc.kateki

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.platform.ContentDocuments
import dev.antomanc.kateki.platform.QuickLogLaunch
import dev.antomanc.kateki.platform.SpeechDictation
import dev.antomanc.kateki.ui.camera.CameraSheetContent
import dev.antomanc.kateki.ui.day.AiSection
import dev.antomanc.kateki.ui.day.AiSettingsViewModel
import dev.antomanc.kateki.ui.day.BackupSection
import dev.antomanc.kateki.ui.day.BackupViewModel
import dev.antomanc.kateki.ui.day.DayRepositories
import dev.antomanc.kateki.ui.day.DayScreen
import dev.antomanc.kateki.ui.day.DayServices
import dev.antomanc.kateki.ui.day.DayViewModel
import dev.antomanc.kateki.ui.day.SettingsSlots
import dev.antomanc.kateki.ui.theme.KatekiTheme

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
                            foods = graph.nutrition,
                            dailyTargets = graph.dailyTargets,
                            weights = graph.weights,
                        ),
                    services =
                        DayServices(
                            engine = graph.engine,
                            estimator = graph.estimator,
                            dictation = SpeechDictation(applicationContext),
                            barcodes = graph.barcodes,
                            photos = graph.photoStore,
                        ),
                    ids = graph.ids,
                    clock = graph.clock,
                    language = graph.language,
                    initialSettings = graph.initialSettings,
                )
            }
        }
    }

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

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        keepSplashUntilLoaded()
        QuickLogLaunch.publishShortcuts(this)
        if (savedInstanceState == null) quickLog(intent)
        addOnNewIntentListener(::quickLog)
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val dark =
                when (state.settings.theme) {
                    ThemePreference.SYSTEM -> isSystemInDarkTheme()
                    ThemePreference.WASHI -> false
                    ThemePreference.SUMI -> true
                }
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
            KatekiTheme(dark = dark) {
                DayScreen(
                    state,
                    viewModel,
                    settingsSlots =
                        SettingsSlots(
                            ai = {
                                val ai by aiSettings.state.collectAsStateWithLifecycle()
                                AiSection(ai, aiSettings)
                            },
                            backup = {
                                val backupState by backup.state.collectAsStateWithLifecycle()
                                BackupSection(backupState, backup)
                            },
                        ),
                    camera = {
                        CameraSheetContent(
                            isLookingUp = state.isLookingUpProduct,
                            photos = (application as KatekiApplication).graph.photoStore,
                            onBarcode = viewModel::onBarcode,
                            onPhoto = viewModel::onPhotoTaken,
                            onPhotoError = viewModel::onPhotoFailed,
                        )
                    },
                )
            }
        }
    }

    /** A launcher shortcut or the widget asked to start logging right away. */
    private fun quickLog(intent: Intent) {
        val request = QuickLogLaunch.parse(intent) ?: return
        QuickLogLaunch.reportUsed(this, request)
        viewModel.onQuickLog(request)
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
