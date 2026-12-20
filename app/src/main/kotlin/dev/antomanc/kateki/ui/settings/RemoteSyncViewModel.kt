package dev.antomanc.kateki.ui.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.sync.RemoteSyncConfig
import dev.antomanc.kateki.core.data.sync.RemoteSyncConfigRepository
import dev.antomanc.kateki.core.data.sync.RemoteSyncEngine
import dev.antomanc.kateki.core.data.sync.SyncTokenStore
import dev.antomanc.kateki.core.data.sync.isValidSyncUrl
import dev.antomanc.kateki.core.sync.AgentActivity
import dev.antomanc.kateki.core.sync.AgentRecord
import dev.antomanc.kateki.core.sync.applyRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Mutually exclusive status for the optional self-hosted Agent Sync (MCP) section. */
@Immutable
sealed interface RemoteSyncUiStatus {
    data object Idle : RemoteSyncUiStatus

    data object Syncing : RemoteSyncUiStatus

    data class Synced(
        val revision: Long,
    ) : RemoteSyncUiStatus

    data class Failed(
        val message: String,
    ) : RemoteSyncUiStatus
}

@Immutable
data class RemoteSyncUiState(
    val records: List<AgentRecord> = emptyList(),
    val activity: List<AgentActivity> = emptyList(),
    val enabled: Boolean = false,
    val savedServerUrl: String = "",
    val serverUrlDraft: String = "",
    val hasToken: Boolean = false,
    val status: RemoteSyncUiStatus = RemoteSyncUiStatus.Idle,
) {
    val draftValid: Boolean get() = isValidSyncUrl(serverUrlDraft)
    val hasUnsavedUrl: Boolean get() = serverUrlDraft.trim().trimEnd('/') != savedServerUrl
    val canSaveUrl: Boolean get() = hasUnsavedUrl && draftValid
    val canEditToken: Boolean get() = !hasUnsavedUrl && isValidSyncUrl(savedServerUrl)
    val canSyncNow: Boolean
        get() = enabled && canEditToken && hasToken && status != RemoteSyncUiStatus.Syncing
}

interface RemoteSyncActions {
    fun onEnabledChange(enabled: Boolean)

    fun onServerUrlDraftChange(url: String)

    fun onServerUrlSave()

    fun onTokenSave(token: String)

    fun onTokenClear()

    fun onRecord(record: AgentRecord, delete: Boolean)

    fun onUndo(id: String)

    fun onSyncNow()
}

class RemoteSyncViewModel(
    private val configRepo: RemoteSyncConfigRepository,
    private val tokenStore: SyncTokenStore,
    private val engine: RemoteSyncEngine,
    private val settings: SettingsRepository,
) : ViewModel(),
    RemoteSyncActions {
    private val syncing = MutableStateFlow(false)
    private val urlDraft = MutableStateFlow<String?>(null)

    val state: StateFlow<RemoteSyncUiState> =
        combine(configRepo.config, tokenStore.hasToken, syncing, urlDraft) { cfg, hasToken, busy, draft ->
            RemoteSyncUiState(
                enabled = cfg.enabled,
                savedServerUrl = cfg.serverUrl,
                serverUrlDraft = draft ?: cfg.serverUrl,
                hasToken = hasToken,
                status = statusOf(cfg, busy),
            )
        }.combine(settings.settings) { state, user ->
            state.copy(records = user.agentMemory.values.mapNotNull(AgentRecord::decode))
        }.combine(
            engine.activity,
        ) { state, activity ->
            state.copy(
                activity = activity,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RemoteSyncUiState())

    override fun onRecord(record: AgentRecord, delete: Boolean) {
        if (!record.valid()) return
        viewModelScope.launch {
            settings.update { it.copy(agentMemory = it.agentMemory.applyRecord(record.key, record.encode().takeUnless { delete })) }
            engine.syncNow()
        }
    }

    override fun onUndo(id: String) {
        viewModelScope.launch { engine.undo(id) }
    }

    override fun onEnabledChange(enabled: Boolean) {
        viewModelScope.launch {
            configRepo.ensureIdentity()
            configRepo.update { it.copy(enabled = enabled, lastError = if (enabled) it.lastError else null) }
        }
    }

    override fun onServerUrlDraftChange(url: String) {
        urlDraft.value = url.replace('\n', ' ')
    }

    override fun onServerUrlSave() {
        val candidate = (urlDraft.value ?: return).trim().trimEnd('/')
        if (!isValidSyncUrl(candidate)) return
        viewModelScope.launch {
            engine.rebindServerUrl(candidate)
            urlDraft.value = null
        }
    }

    override fun onTokenSave(token: String) {
        viewModelScope.launch {
            val savedUrl = configRepo.current().serverUrl
            val pendingDraft = urlDraft.value?.trim()?.trimEnd('/')
            if ((pendingDraft != null && pendingDraft != savedUrl) || !isValidSyncUrl(savedUrl)) return@launch
            tokenStore.write(token)
            configRepo.update { it.copy(lastError = null) }
        }
    }

    override fun onTokenClear() {
        viewModelScope.launch {
            tokenStore.write(null)
            configRepo.update { it.copy(lastError = null) }
        }
    }

    override fun onSyncNow() {
        if (syncing.value) return
        viewModelScope.launch {
            syncing.value = true
            try {
                engine.syncNow()
            } finally {
                syncing.value = false
            }
        }
    }

    private fun statusOf(
        cfg: RemoteSyncConfig,
        busy: Boolean,
    ): RemoteSyncUiStatus =
        when {
            busy -> RemoteSyncUiStatus.Syncing
            !cfg.lastError.isNullOrBlank() -> RemoteSyncUiStatus.Failed(cfg.lastError.orEmpty())
            cfg.lastSuccessMs != null -> RemoteSyncUiStatus.Synced(cfg.snapshotRevision)
            else -> RemoteSyncUiStatus.Idle
        }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
