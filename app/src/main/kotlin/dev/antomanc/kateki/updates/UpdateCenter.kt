package dev.antomanc.kateki.updates

import android.content.Context
import dev.antomanc.kateki.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.File
import java.io.IOException

internal enum class UpdatePhase { IDLE, CHECKING, CURRENT, DOWNLOADING, READY, OFFLINE, INVALID }

internal data class UpdateState(
    val automatic: Boolean = false,
    val offer: StableRelease? = null,
    val skipped: String = "",
    val phase: UpdatePhase = UpdatePhase.IDLE,
) {
    val visible get() = offer?.takeUnless { it.version == skipped }
    val busy get() = phase == UpdatePhase.DOWNLOADING || phase == UpdatePhase.CHECKING

    fun checked(candidate: StableRelease?, manual: Boolean): UpdateState =
        copy(
            offer = candidate,
            skipped = if (manual) "" else skipped,
            phase = if (manual && candidate == null) UpdatePhase.CURRENT else UpdatePhase.IDLE,
        )
}

/**
 * The periodic worker only checks a small public manifest. An explicit foreground tap owns each
 * transfer. No APK, no “install unknown apps” settings and no installer are opened by the worker.
 */
internal class UpdateCenter(
    private val context: Context,
    private val fetch: suspend () -> StableRelease? = { GitHubUpdates().latest(BuildConfig.VERSION_NAME) },
    private val schedule: (Boolean) -> Unit = { scheduleChecks(context, it) },
    private val enabled: Boolean = BuildConfig.GITHUB_UPDATES,
    private val transfer: suspend (StableRelease, File) -> Unit = { release, file -> GitHubUpdates().download(release, file) },
    private val verify: (File, StableRelease) -> Unit = context::verifyArchive,
) {
    private val mutex = Mutex()
    private val journal by lazy { UpdateJournal(context.noBackupFilesDir) }
    private val directory get() = File(context.cacheDir, "updates")
    private val staging get() = File(context.cacheDir, "kateki-update.part.apk")
    private val mutable = MutableStateFlow(UpdateState())
    private var loaded = false
    val state = mutable.asStateFlow()

    private fun load() {
        if (!loaded) {
            mutable.value = journal.read(BuildConfig.VERSION_NAME)
            loaded = true
            // A previous install, upgrade or interrupted transfer must not leave an APK indefinitely.
            staging.delete()
            directory.listFiles()?.filter { it.isFile }?.forEach { it.delete() }
        }
    }

    suspend fun start() =
        locked {
            if (mutable.value.automatic) schedule(true)
        }

    suspend fun daily(on: Boolean) =
        locked {
            persist(mutable.value.copy(automatic = on))
            schedule(on)
        }

    suspend fun skip() =
        locked {
            val shown = mutable.value.visible ?: return@locked
            file(shown).delete()
            persist(mutable.value.copy(skipped = shown.version, phase = UpdatePhase.IDLE))
        }

    suspend fun checkForUpdates(manual: Boolean): Boolean =
        locked {
            val previous = mutable.value
            if (!manual && (!previous.automatic || previous.phase == UpdatePhase.READY)) return@locked
            if (manual) mutable.value = previous.copy(phase = UpdatePhase.CHECKING)
            val candidate = fetch()
            currentCoroutineContext().ensureActive()
            if (candidate != previous.offer) previous.offer?.let { file(it).delete() }
            persist(previous.checked(candidate, manual))
        }

    /** Install is deliberately a separate tap. Reopen after Android's permission screen without downloading again. */
    suspend fun download() =
        locked {
            val release = mutable.value.visible ?: return@locked
            if (mutable.value.phase == UpdatePhase.READY) return@locked
            mutable.value = mutable.value.copy(phase = UpdatePhase.DOWNLOADING)
            check(directory.isDirectory || directory.mkdirs())
            val partial = staging
            try {
                transfer(release, partial)
                currentCoroutineContext().ensureActive()
                verify(partial, release)
                check(partial.renameTo(file(release)))
                mutable.value = mutable.value.copy(phase = UpdatePhase.READY)
            } finally {
                partial.delete()
            }
        }

    suspend fun verifiedFile(): File? {
        var result: File? = null
        locked {
            val release = mutable.value.visible ?: return@locked
            val apk = file(release)
            require(mutable.value.phase == UpdatePhase.READY && apk.length() == release.bytes)
            verify(apk, release)
            result = apk
        }
        return result
    }

    private fun file(release: StableRelease) = File(directory, "kateki-${release.version}.apk")

    private fun persist(state: UpdateState) {
        journal.write(state)
        mutable.value = state
    }

    // One coordinator for UI and worker: a late check cannot race a skip, an opt-out or a download.
    private suspend fun locked(action: suspend () -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            if (!enabled) return@withContext true
            mutex.withLock {
                load()
                val before = mutable.value
                try {
                    action()
                    true
                } catch (cancelled: CancellationException) {
                    mutable.value = before
                    throw cancelled
                } catch (_: IOException) {
                    failed(before, UpdatePhase.OFFLINE)
                } catch (_: JSONException) {
                    failed(before, UpdatePhase.INVALID)
                } catch (_: RuntimeException) {
                    // Android package parsing, absent or malformed assets, rejected digests and stale cache.
                    failed(before, UpdatePhase.INVALID)
                }
            }
        }

    private fun failed(before: UpdateState, reason: UpdatePhase): Boolean {
        mutable.value = before.copy(phase = reason)
        return false
    }
}
