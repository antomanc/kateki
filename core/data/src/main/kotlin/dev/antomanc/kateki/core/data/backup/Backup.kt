package dev.antomanc.kateki.core.data.backup

import android.net.Uri
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.db.ClarificationJson
import dev.antomanc.kateki.core.data.db.DayKindEntity
import dev.antomanc.kateki.core.data.db.FoodMemoryEntity
import dev.antomanc.kateki.core.data.db.FoodPresetEntity
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import dev.antomanc.kateki.core.data.db.MealEntity
import dev.antomanc.kateki.core.data.db.MealItemEntity
import dev.antomanc.kateki.core.data.db.MealWithItems
import dev.antomanc.kateki.core.data.db.NutrientsJson
import dev.antomanc.kateki.core.data.db.StorageJson
import dev.antomanc.kateki.core.data.db.decodeItems
import dev.antomanc.kateki.core.data.db.encodeItems
import dev.antomanc.kateki.core.data.db.toEntity
import dev.antomanc.kateki.core.data.db.toModel
import dev.antomanc.kateki.core.data.plan.toEntity
import dev.antomanc.kateki.core.data.plan.toModel
import dev.antomanc.kateki.core.data.toModel
import dev.antomanc.kateki.core.model.AiConfig
import dev.antomanc.kateki.core.model.AiProvider
import dev.antomanc.kateki.core.model.DietPreferences
import dev.antomanc.kateki.core.model.DietaryProfile
import dev.antomanc.kateki.core.model.FoodMemory
import dev.antomanc.kateki.core.model.MealItem
import dev.antomanc.kateki.core.model.MealStatus
import dev.antomanc.kateki.core.model.Nutrients
import dev.antomanc.kateki.core.model.NutritionSource
import dev.antomanc.kateki.core.model.Targets
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.core.model.UserSettings
import dev.antomanc.kateki.core.model.WeightState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What a backup holds, for the confirmation the user sees. */
data class BackupSummary(
    val meals: Int,
    val presets: Int,
    val photos: Int,
)

/** The file is not a Kateki backup, or one from a newer version than this app reads. */
class InvalidBackupException(
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * The user's whole notebook as one zip: `kateki-backup.json` (meals with what was typed,
 * usuals, learned portions, settings, the plan with its phases and check-ins, and the weight
 * log) and `photos/`. API keys are never in it, nor the Health
 * Connect switch, which needs this device's permission. Restoring replaces everything.
 */
class BackupService(
    private val database: KatekiDatabase,
    private val settings: SettingsRepository,
    private val photos: File,
    private val appVersion: String,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Runs once a restore is in: older backups carry no nutrients, which the backfill fills. */
    private val afterRestore: suspend () -> Unit = {},
    /** Optional serialization wrapper around the entire restore (e.g. pausing remote sync). */
    private val aroundRestore: suspend (suspend () -> BackupSummary) -> BackupSummary = { it() },
) {
    private val dao = database.backup()

    suspend fun export(out: OutputStream): BackupSummary =
        withContext(dispatcher) {
            val zone = clock.zone
            val files = mutableMapOf<String, File>()

            fun archived(uri: String?): String? {
                val file = ownPhoto(uri) ?: return uri
                return "$PHOTOS${file.name}".also { files[it] = file }
            }
            val backup =
                BackupJson(
                    exportedAt = Instant.now(clock).toString(),
                    app = appVersion,
                    settings = settings.settings.first().toBackup(),
                    meals = dao.meals().map { it.toBackup(zone, ::archived) },
                    presets = dao.presets().map { it.toBackup(::archived) },
                    foodMemory = dao.memories().map { it.toBackup() },
                    weightLogs = dao.weightLogs().map { it.toBackup() },
                    planBudgets = dao.planBudgets().map { it.toModel().toBackup() },
                    dayKinds = dao.dayKinds().map { it.toBackup() },
                    phases = dao.phases().map { it.toModel().toBackup() },
                    checkInLogs = dao.checkInLogs().map { it.toModel().toBackup() },
                )
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry(ENTRY))
                zip.write(BackupFormat.encodeToString(BackupJson.serializer(), backup).toByteArray())
                zip.closeEntry()
                files.forEach { (name, file) ->
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            BackupSummary(backup.meals.size, backup.presets.size, files.size)
        }

    /** Replaces meals, usuals, learned portions and settings with the backup's. */
    suspend fun restore(input: InputStream): BackupSummary =
        aroundRestore {
            withContext(dispatcher) {
                val staged = File(photos.parentFile, "${photos.name}.restoring").apply { deleteRecursively() }
                try {
                    val backup = unpack(input, staged)
                    val restored = mutableSetOf<String>()

                    fun local(path: String?): String? {
                        if (path == null || !path.startsWith(PHOTOS)) return path
                        val name = path.removePrefix(PHOTOS)
                        if (!File(staged, name).isFile) return null
                        restored += name
                        return Uri.fromFile(File(photos, name)).toString()
                    }
                    val meals = backup.meals.map { it.toEntity(::local) }
                    val presets = backup.presets.map { it.toEntity(::local) }
                    val phases = backup.phases.map { it.toModel().toEntity() }
                    val checkIns = backup.checkInLogs.map { it.toModel().toEntity() }
                    database.useWriterConnection { connection ->
                        connection.immediateTransaction {
                            dao.clearMeals()
                            dao.clearPresets()
                            dao.clearMemories()
                            dao.clearPlanBudgets()
                            dao.clearDayKinds()
                            dao.clearWeightLogs()
                            dao.clearPhases()
                            dao.clearCheckInLogs()
                            database.syncReceipts().clearAll()
                            dao.insertMeals(meals.map { it.first })
                            dao.insertItems(meals.flatMap { it.second })
                            dao.insertPresets(presets)
                            dao.insertMemories(
                                backup.foodMemory.filter { FoodMemory.isScannedKey(it.canonicalKey) }.map { it.toEntity() },
                            )
                            dao.insertPlanBudgets(backup.budgets().map { it.toEntity() })
                            dao.insertDayKinds(backup.kinds().map { (date, kind) -> DayKindEntity(date, kind) })
                            dao.insertWeightLogs(backup.weightLogs.map { it.toEntity() })
                            dao.insertPhases(phases)
                            dao.insertCheckInLogs(checkIns)
                        }
                    }
                    settings.update { current -> backup.settings.applyTo(current) }
                    photos.mkdirs()
                    photos.listFiles()?.forEach { it.delete() }
                    restored.forEach { name -> File(staged, name).copyTo(File(photos, name), overwrite = true) }
                    afterRestore()
                    BackupSummary(meals.size, presets.size, restored.size)
                } finally {
                    staged.deleteRecursively()
                }
            }
        }

    private fun unpack(
        input: InputStream,
        staged: File,
    ): BackupJson {
        var backup: BackupJson? = null
        ZipInputStream(input).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                val photo = photoName(entry)
                when {
                    entry.name == ENTRY -> backup = decode(zip.readBytes().decodeToString())
                    photo != null -> File(staged.apply { mkdirs() }, photo).outputStream().use { zip.copyTo(it) }
                }
            }
        }
        return backup ?: throw InvalidBackupException("No $ENTRY in the archive")
    }

    /** A flat file name under `photos/`; an entry that would climb out of the folder gets none. */
    private fun photoName(entry: ZipEntry): String? {
        if (entry.isDirectory || !entry.name.startsWith(PHOTOS)) return null
        val name = entry.name.removePrefix(PHOTOS)
        return name.takeIf { it.isNotEmpty() && it != ".." && it.none { char -> char == '/' || char == '\\' } }
    }

    private fun decode(text: String): BackupJson {
        val backup = parse(text)
        val problem =
            when {
                backup.format != FORMAT -> "Not a Kateki backup"
                backup.version > VERSION -> "Backup version ${backup.version} is newer than this app"
                backup.settings.supplements?.any { it.toModel() == null } == true -> "Unreadable supplement in $ENTRY"
                !backup.hasReadableDates() -> "Unreadable date in a phase or check-in of $ENTRY"
                else -> return backup
            }
        throw InvalidBackupException(problem)
    }

    private fun parse(text: String): BackupJson =
        try {
            BackupFormat.decodeFromString(BackupJson.serializer(), text)
        } catch (e: SerializationException) {
            throw InvalidBackupException("Unreadable $ENTRY", e)
        } catch (e: IllegalArgumentException) {
            throw InvalidBackupException("Unreadable $ENTRY", e)
        }

    /** The photo file behind [uri], when it is one of the app's own. */
    private fun ownPhoto(uri: String?): File? {
        val path = uri?.let { Uri.parse(it) }?.takeIf { it.scheme == "file" }?.path ?: return null
        val file = File(path)
        return file.takeIf { it.isFile && it.parentFile?.canonicalPath == photos.canonicalPath }
    }

    companion object {
        const val FORMAT = "kateki-backup"
        const val VERSION = 10
        const val ENTRY = "kateki-backup.json"
        private const val PHOTOS = "photos/"

        private val BackupFormat =
            Json {
                ignoreUnknownKeys = true
                prettyPrint = true
                encodeDefaults = true
            }
    }
}
