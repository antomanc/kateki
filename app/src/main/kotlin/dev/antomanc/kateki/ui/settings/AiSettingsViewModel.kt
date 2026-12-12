package dev.antomanc.kateki.ui.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.ai.AiSetup
import dev.antomanc.kateki.core.ai.llm.LlmClient
import dev.antomanc.kateki.core.ai.llm.LlmException
import dev.antomanc.kateki.core.ai.reasonFor
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.secrets.ApiKeyStore
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.EstimationErrorReason
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The result of asking the provider for its models, which also proves the key works. */
@Immutable
sealed interface KeyCheck {
    data object Idle : KeyCheck

    data object Checking : KeyCheck

    data class Valid(
        val models: ImmutableList<String>,
    ) : KeyCheck

    data class Failed(
        val reason: EstimationErrorReason,
    ) : KeyCheck
}

@Immutable
data class AiSettingsState(
    val provider: AiProvider? = null,
    val model: String = "",
    val fastModel: String = "",
    val baseUrl: String = "",
    val hasKey: Boolean = false,
    val check: KeyCheck = KeyCheck.Idle,
    /** False until the saved settings are read: the section waits before deciding how to open. */
    val isLoaded: Boolean = false,
) {
    val serverValid: Boolean get() = provider != AiProvider.CUSTOM || AiConfig.validServer(baseUrl)

    /** A provider, a model, and a key when the provider needs one. */
    val isConfigured: Boolean
        get() = provider != null && serverValid && model.isNotBlank() && (hasKey || !provider.needsKey)
}

interface AiSettingsActions {
    fun onProviderSelect(provider: AiProvider)

    /** Encrypts and stores the key, then checks it. The key never comes back to the UI. */
    fun onApiKeySave(key: String)

    fun onApiKeyClear()

    fun onModelChange(model: String)

    fun onFastModelChange(model: String)

    fun onBaseUrlChange(baseUrl: String)

    fun onCheck()
}

/** The AI provider part of settings (SPEC §7, BYOK). */
class AiSettingsViewModel(
    private val settings: SettingsRepository,
    private val keys: ApiKeyStore,
    private val clientFor: (AiSetup) -> LlmClient,
) : ViewModel(),
    AiSettingsActions {
    private val check = MutableStateFlow<KeyCheck>(KeyCheck.Idle)
    private var checkJob: Job? = null

    val state: StateFlow<AiSettingsState> =
        combine(
            settings.settings.map { it.ai }.distinctUntilChanged(),
            keys.providersWithKey,
            check,
        ) { ai, withKey, check ->
            AiSettingsState(
                provider = ai?.provider,
                model = ai?.model.orEmpty(),
                fastModel = ai?.fastModel.orEmpty(),
                baseUrl = ai?.baseUrl.orEmpty(),
                hasKey = ai != null && ai.provider in withKey,
                check = check,
                isLoaded = true,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), AiSettingsState())

    private suspend fun current(): AiConfig? = settings.settings.first().ai

    override fun onProviderSelect(provider: AiProvider) {
        viewModelScope.launch {
            if (current()?.provider == provider) return@launch
            settings.update { it.copy(ai = AiConfig(provider, provider.suggestedModel.orEmpty())) }
            resetCheck()
            if (provider in keys.providersWithKey.value) runCheck()
        }
    }

    override fun onApiKeySave(key: String) {
        if (key.isBlank()) return
        viewModelScope.launch {
            val provider = current()?.provider ?: return@launch
            keys.write(provider, key)
            runCheck()
        }
    }

    override fun onApiKeyClear() {
        viewModelScope.launch {
            val provider = current()?.provider ?: return@launch
            keys.write(provider, null)
            resetCheck()
        }
    }

    override fun onModelChange(model: String) = updateConfig { it.copy(model = model.trim()) }

    override fun onFastModelChange(model: String) =
        updateConfig { it.copy(fastModel = model.trim().takeIf { trimmed -> trimmed.isNotEmpty() }) }

    override fun onBaseUrlChange(baseUrl: String) {
        updateConfig { it.copy(baseUrl = baseUrl.trim()) }
        resetCheck()
    }

    override fun onCheck() {
        viewModelScope.launch { runCheck() }
    }

    private fun updateConfig(transform: (AiConfig) -> AiConfig) {
        viewModelScope.launch { settings.update { it.copy(ai = it.ai?.let(transform)) } }
    }

    private fun resetCheck() {
        checkJob?.cancel()
        check.value = KeyCheck.Idle
    }

    /** Lists the provider's models; a newer check replaces one still running. */
    private suspend fun runCheck() {
        val config = current() ?: return
        resetCheck()
        if (!AiConfig.validServer(config.baseUrl)) return
        checkJob =
            viewModelScope.launch {
                check.value = KeyCheck.Checking
                check.value =
                    try {
                        val client = clientFor(AiSetup(config, keys.read(config.provider)))
                        withTimeoutOrNull(CATALOG_TIMEOUT_MS) { KeyCheck.Valid(client.models().toImmutableList()) }
                            ?: KeyCheck.Failed(EstimationErrorReason.TIMEOUT)
                    } catch (e: LlmException) {
                        KeyCheck.Failed(reasonFor(e.kind))
                    }
            }
    }

    private companion object {
        const val CATALOG_TIMEOUT_MS = 15_000L
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
