package dev.antomanc.kateki.core.data.sync

import dev.antomanc.kateki.core.data.secrets.SecretCipher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.GeneralSecurityException

/** Keystore-encrypted storage for the optional self-hosted sync Bearer token (never in backups). */
interface SyncTokenStore {
    /** Whether a token is stored, for the Settings UI; never exposes the secret itself. */
    val hasToken: StateFlow<Boolean>

    suspend fun read(): String?

    /** Saves [token], or clears it when null or blank. */
    suspend fun write(token: String?)
}

class EncryptedFileSyncTokenStore(
    private val file: File,
    private val cipher: SecretCipher,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SyncTokenStore {
    private val present = MutableStateFlow(file.exists())
    override val hasToken: StateFlow<Boolean> = present.asStateFlow()
    private val lock = Mutex()

    override suspend fun read(): String? =
        lock.withLock {
            withContext(dispatcher) {
                if (!file.exists()) return@withContext null
                try {
                    cipher.decrypt(file.readBytes()).decodeToString()
                } catch (_: GeneralSecurityException) {
                    file.delete()
                    present.value = false
                    null
                }
            }
        }

    override suspend fun write(token: String?) {
        val value = token?.trim().orEmpty()
        lock.withLock {
            withContext(dispatcher) {
                if (value.isEmpty()) {
                    check(!file.exists() || file.delete()) { "Could not clear sync token" }
                } else {
                    file.parentFile?.mkdirs()
                    val temp = File(file.parentFile, "${file.name}.tmp")
                    temp.writeBytes(cipher.encrypt(value.encodeToByteArray()))
                    check(temp.renameTo(file)) { "Could not save sync token" }
                }
            }
            present.value = value.isNotEmpty()
        }
    }
}

class InMemorySyncTokenStore(
    initial: String? = null,
) : SyncTokenStore {
    private var secret: String? = initial?.trim()?.takeIf { it.isNotEmpty() }
    private val present = MutableStateFlow(secret != null)
    override val hasToken: StateFlow<Boolean> = present.asStateFlow()

    override suspend fun read(): String? = secret

    override suspend fun write(token: String?) {
        secret = token?.trim()?.takeIf { it.isNotEmpty() }
        present.value = secret != null
    }
}
