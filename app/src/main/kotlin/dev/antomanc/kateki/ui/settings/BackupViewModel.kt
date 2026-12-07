package dev.antomanc.kateki.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.antomanc.kateki.core.data.backup.BackupService
import dev.antomanc.kateki.core.data.backup.BackupSummary
import dev.antomanc.kateki.core.data.backup.InvalidBackupException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.LocalDate

/** Streams behind the documents the user picks in the system file picker. */
interface Documents {
    fun output(uri: String): OutputStream

    fun input(uri: String): InputStream
}

sealed interface BackupState {
    data object Idle : BackupState

    /** Restoring overwrites the notebook: the section asks before opening the file picker. */
    data object ConfirmingRestore : BackupState

    data object Working : BackupState

    data class Exported(
        val summary: BackupSummary,
    ) : BackupState

    data class Restored(
        val summary: BackupSummary,
    ) : BackupState

    /** [notABackup]: the file was read but is not a Kateki backup (or a newer one). */
    data class Failed(
        val restoring: Boolean,
        val notABackup: Boolean = false,
    ) : BackupState
}

interface BackupActions {
    /** Name the file picker suggests, e.g. `kateki-backup-2026-12-04.zip`. */
    fun suggestedName(): String

    fun onExport(uri: String)

    /** Asks to confirm a restore, or takes the question back if it is showing. */
    fun onRequestRestore()

    fun onCancelRestore()

    fun onRestore(uri: String)
}

class BackupViewModel(
    private val backup: BackupService,
    private val documents: Documents,
    private val clock: Clock,
) : ViewModel(),
    BackupActions {
    private val mutableState = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = mutableState.asStateFlow()

    override fun suggestedName(): String = "kateki-backup-${LocalDate.now(clock)}.zip"

    override fun onExport(uri: String) =
        run(restoring = false) {
            BackupState.Exported(documents.output(uri).use { backup.export(it) })
        }

    override fun onRequestRestore() =
        mutableState.update {
            when (it) {
                BackupState.Working -> it
                BackupState.ConfirmingRestore -> BackupState.Idle
                else -> BackupState.ConfirmingRestore
            }
        }

    override fun onCancelRestore() = mutableState.update { if (it == BackupState.ConfirmingRestore) BackupState.Idle else it }

    override fun onRestore(uri: String) =
        run(restoring = true) {
            BackupState.Restored(documents.input(uri).use { backup.restore(it) })
        }

    private fun run(
        restoring: Boolean,
        work: suspend () -> BackupState,
    ) {
        if (mutableState.value == BackupState.Working) return
        mutableState.value = BackupState.Working
        viewModelScope.launch {
            mutableState.value =
                try {
                    work()
                } catch (_: InvalidBackupException) {
                    BackupState.Failed(restoring, notABackup = true)
                } catch (_: IOException) {
                    BackupState.Failed(restoring)
                } catch (_: SecurityException) {
                    // The picked document is no longer readable or writable by the app.
                    BackupState.Failed(restoring)
                }
        }
    }
}
