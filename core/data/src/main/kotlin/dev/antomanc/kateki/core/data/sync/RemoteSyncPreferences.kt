package dev.antomanc.kateki.core.data.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import java.net.URI
import java.util.UUID

/** Device-local configuration and sync state for optional Agent Sync (MCP). Excluded from backups. */
data class RemoteSyncConfig(
    val enabled: Boolean = false,
    val serverUrl: String = "",
    val deviceId: String = "",
    val syncEpoch: String = "",
    val snapshotRevision: Long = 0L,
    val lastSuccessMs: Long? = null,
    val lastError: String? = null,
) {
    val isReady: Boolean get() = enabled && isValidSyncUrl(serverUrl)
}

/**
 * Validates that [rawUrl] is a clean HTTPS base URL without embedded credentials, query, or
 * fragment. Loopback `http://127.0.0.1` / `http://localhost` is allowed for local testing only.
 */
fun isValidSyncUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return false
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
    if (uri.userInfo != null || uri.query != null || uri.fragment != null) return false
    return when (scheme) {
        "https" -> true
        "http" -> host == "127.0.0.1" || host == "localhost"
        else -> false
    }
}

interface RemoteSyncConfigRepository {
    val config: Flow<RemoteSyncConfig>

    suspend fun current(): RemoteSyncConfig

    suspend fun update(transform: (RemoteSyncConfig) -> RemoteSyncConfig)

    /** Ensures deviceId and syncEpoch exist, returning the initialized config. */
    suspend fun ensureIdentity(): RemoteSyncConfig

    /** Bumps syncEpoch (e.g. after a backup restore) so stale inbox commands are invalidated. */
    suspend fun rotateEpoch()
}

class DataStoreRemoteSyncConfigRepository(
    private val store: DataStore<Preferences>,
) : RemoteSyncConfigRepository {
    override val config: Flow<RemoteSyncConfig> = store.data.map { it.toConfig() }.distinctUntilChanged()

    override suspend fun current(): RemoteSyncConfig = config.first()

    override suspend fun update(transform: (RemoteSyncConfig) -> RemoteSyncConfig) {
        store.edit { prefs ->
            val next = transform(prefs.toConfig())
            prefs[ENABLED] = next.enabled
            prefs[SERVER_URL] = next.serverUrl.trim().trimEnd('/')
            if (next.deviceId.isNotEmpty()) prefs[DEVICE_ID] = next.deviceId
            if (next.syncEpoch.isNotEmpty()) prefs[SYNC_EPOCH] = next.syncEpoch
            prefs[SNAPSHOT_REVISION] = next.snapshotRevision
            val success = next.lastSuccessMs
            if (success == null) prefs.remove(LAST_SUCCESS_MS) else prefs[LAST_SUCCESS_MS] = success
            val err = next.lastError?.takeIf { it.isNotBlank() }
            if (err == null) prefs.remove(LAST_ERROR) else prefs[LAST_ERROR] = err
        }
    }

    override suspend fun ensureIdentity(): RemoteSyncConfig {
        var result = RemoteSyncConfig()
        store.edit { prefs ->
            val current = prefs.toConfig()
            val deviceId = current.deviceId.ifEmpty { UUID.randomUUID().toString() }
            val epoch = current.syncEpoch.ifEmpty { UUID.randomUUID().toString() }
            prefs[DEVICE_ID] = deviceId
            prefs[SYNC_EPOCH] = epoch
            result = current.copy(deviceId = deviceId, syncEpoch = epoch)
        }
        return result
    }

    override suspend fun rotateEpoch() {
        store.edit { prefs ->
            prefs[SYNC_EPOCH] = UUID.randomUUID().toString()
            prefs[SNAPSHOT_REVISION] = 0L
        }
    }

    private fun Preferences.toConfig() =
        RemoteSyncConfig(
            enabled = this[ENABLED] ?: false,
            serverUrl = this[SERVER_URL].orEmpty(),
            deviceId = this[DEVICE_ID].orEmpty(),
            syncEpoch = this[SYNC_EPOCH].orEmpty(),
            snapshotRevision = this[SNAPSHOT_REVISION] ?: 0L,
            lastSuccessMs = this[LAST_SUCCESS_MS],
            lastError = this[LAST_ERROR],
        )

    companion object {
        const val FILE_NAME = "remote_sync.preferences_pb"
        private val ENABLED = booleanPreferencesKey("enabled")
        private val SERVER_URL = stringPreferencesKey("server_url")
        private val DEVICE_ID = stringPreferencesKey("device_id")
        private val SYNC_EPOCH = stringPreferencesKey("sync_epoch")
        private val SNAPSHOT_REVISION = longPreferencesKey("snapshot_revision")
        private val LAST_SUCCESS_MS = longPreferencesKey("last_success_ms")
        private val LAST_ERROR = stringPreferencesKey("last_error")

        fun create(file: File): DataStoreRemoteSyncConfigRepository {
            file.parentFile?.mkdirs()
            return DataStoreRemoteSyncConfigRepository(PreferenceDataStoreFactory.create { file })
        }
    }
}
