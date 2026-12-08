package dev.antomanc.kateki.core.data.secrets

import dev.antomanc.kateki.core.model.AiProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.GeneralSecurityException

/** API keys, one per provider (SPEC §3.4). Keys never leave this store except to be sent to their provider. */
interface ApiKeyStore {
    /** Providers that have a key, for the settings screen; never the keys themselves. */
    val providersWithKey: StateFlow<Set<AiProvider>>

    suspend fun read(provider: AiProvider): String?

    /** Saves [key], or forgets the provider's key when it is null or blank. */
    suspend fun write(
        provider: AiProvider,
        key: String?,
    )
}

/** Encrypts and decrypts small secrets; on Android the key never leaves the Keystore. */
interface SecretCipher {
    fun encrypt(plain: ByteArray): ByteArray

    fun decrypt(sealed: ByteArray): ByteArray
}

/**
 * One encrypted file per provider in [directory] (on Android, under `noBackupFilesDir`, so keys
 * are not copied into backups). A file that no longer decrypts, e.g. after the Keystore key was
 * wiped, is deleted and reads as no key, so settings ask for the key again.
 */
class EncryptedFileKeyStore(
    private val directory: File,
    private val cipher: SecretCipher,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ApiKeyStore {
    private val present = MutableStateFlow(AiProvider.entries.filter { file(it).exists() }.toSet())
    override val providersWithKey: StateFlow<Set<AiProvider>> = present.asStateFlow()

    /** One read or write at a time, so a read that fails to decrypt never deletes a key saved meanwhile. */
    private val lock = Mutex()

    override suspend fun read(provider: AiProvider): String? =
        lock.withLock { readLocked(provider) }

    private suspend fun readLocked(provider: AiProvider): String? =
        withContext(dispatcher) {
            val file = file(provider)
            if (!file.exists()) return@withContext null
            try {
                cipher.decrypt(file.readBytes()).decodeToString()
            } catch (_: GeneralSecurityException) {
                // The Keystore key is gone, so this file never decrypts again: the key must be entered anew.
                file.delete()
                present.update { it - provider }
                null
            }
        }

    override suspend fun write(
        provider: AiProvider,
        key: String?,
    ) {
        val value = key?.trim().orEmpty()
        lock.withLock { writeLocked(provider, value) }
    }

    private suspend fun writeLocked(
        provider: AiProvider,
        value: String,
    ) {
        withContext(dispatcher) {
            val file = file(provider)
            if (value.isEmpty()) {
                file.delete()
            } else {
                directory.mkdirs()
                val temp = File(directory, "${file.name}.tmp")
                temp.writeBytes(cipher.encrypt(value.encodeToByteArray()))
                check(temp.renameTo(file)) { "Could not save the key" }
            }
        }
        present.update { if (value.isEmpty()) it - provider else it + provider }
    }

    private fun file(provider: AiProvider) = File(directory, "${provider.name.lowercase()}.key")
}

/** For tests and previews. */
class InMemoryApiKeyStore(
    initial: Map<AiProvider, String> = emptyMap(),
) : ApiKeyStore {
    private val keys = initial.toMutableMap()
    private val present = MutableStateFlow(keys.keys.toSet())
    override val providersWithKey: StateFlow<Set<AiProvider>> = present.asStateFlow()

    override suspend fun read(provider: AiProvider): String? = keys[provider]

    override suspend fun write(
        provider: AiProvider,
        key: String?,
    ) {
        if (key.isNullOrBlank()) keys.remove(provider) else keys[provider] = key.trim()
        present.value = keys.keys.toSet()
    }
}
