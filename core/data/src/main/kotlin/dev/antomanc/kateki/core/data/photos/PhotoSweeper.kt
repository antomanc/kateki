package dev.antomanc.kateki.core.data.photos

import android.net.Uri
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.time.Duration

/**
 * Deletes meal photos that no meal or usual points to any more: deleted meals, replaced or
 * abandoned drafts, meals a restore left out. A meal shares its file with the repeats and usuals
 * made from it, so a photo goes only when nothing refers to it. Files younger than [grace] stay:
 * a photo still waiting in the dock is not in the database yet.
 */
class PhotoSweeper(
    database: KatekiDatabase,
    private val directory: File,
    private val clock: Clock,
    private val grace: Duration = Duration.ofDays(1),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val dao = database.backup()

    /** Returns how many files were deleted. */
    suspend fun sweep(): Int {
        val referenced = dao.photoUris().mapNotNullTo(HashSet()) { uri -> Uri.parse(uri).path?.let { File(it).canonicalPath } }
        return withContext(dispatcher) {
            val cutoff = clock.millis() - grace.toMillis()
            directory
                .listFiles()
                .orEmpty()
                .filter { it.isFile && it.lastModified() < cutoff && it.canonicalPath !in referenced }
                .count { it.delete() }
        }
    }
}
