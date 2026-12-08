package dev.antomanc.kateki.core.data.health

import dev.antomanc.kateki.core.data.SettingsRepository
import dev.antomanc.kateki.core.data.WeightRepository
import dev.antomanc.kateki.core.model.WeightEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.concurrent.atomic.AtomicBoolean

/** Body weight in a health store: weigh-ins other apps and scales wrote, and the ones Kateki writes. */
interface HealthWeights {
    /** Weigh-ins since [from] written by other apps; the ones Kateki wrote are left out. */
    suspend fun read(from: LocalDate): List<WeightEntry>

    /** Writes or replaces the day's weigh-in. */
    suspend fun write(entry: WeightEntry)

    suspend fun delete(date: LocalDate)
}

/**
 * The weight log, synced with [HealthWeights] while `settings.healthWeight` is on. Weigh-ins
 * logged here are written out in [scope], so logging never waits; [sync] reads the last
 * [SYNC_DAYS] days back in, and on a day with two weigh-ins the later one wins. A day Health
 * Connect could not take is kept in [pending] and written again by [sync] first.
 */
class SyncedWeightRepository(
    private val local: WeightRepository,
    private val health: HealthWeights,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val pending: PendingHealthChanges = InMemoryPendingHealthChanges(),
) : WeightRepository {
    private val mutex = Mutex()
    private val syncing = AtomicBoolean(false)

    override val weights: Flow<List<WeightEntry>> = local.weights

    override suspend fun log(
        date: LocalDate,
        weightKg: Double,
    ) {
        local.log(date, weightKg)
        mirror(date)
    }

    override suspend fun put(entry: WeightEntry) = local.put(entry)

    override suspend fun delete(date: LocalDate) {
        local.delete(date)
        mirror(date)
    }

    /**
     * Reads new weigh-ins from the health store; does nothing while the switch is off. A call
     * while another sync runs returns at once (the activity and the trend tab both ask on resume).
     */
    suspend fun sync() {
        if (!syncing.compareAndSet(false, true)) return
        try {
            read()
        } finally {
            syncing.set(false)
        }
    }

    private suspend fun read() {
        mutex.withLock {
            if (settings.settings.first().healthWeight) {
                if (retryPending()) pull()
            } else {
                pending.clear(HealthRecordKind.WEIGHT)
            }
        }
    }

    /** Reads other apps' weigh-ins of the last [SYNC_DAYS] days in; the later of a day wins. */
    private suspend fun pull() {
        val from = LocalDate.now(clock).minusDays(SYNC_DAYS)
        val remote =
            try {
                health.read(from)
            } catch (_: SinkRevokedException) {
                settings.update { it.copy(healthWeight = false) }
                return
            } catch (_: HealthUnavailableException) {
                return
            }
        val mine = local.weights.first().associateBy { it.date }
        remote
            .groupBy { it.date }
            .map { (_, sameDay) -> sameDay.maxBy { it.timestampMs } }
            .filter { entry -> mine[entry.date].let { it == null || it.timestampMs < entry.timestampMs } }
            .forEach { local.put(it) }
    }

    private fun mirror(date: LocalDate) {
        scope.launch {
            mutex.withLock {
                if (settings.settings.first().healthWeight) push(date)
            }
        }
    }

    /** Writes again each day Health Connect missed; false when it still refuses one. */
    private suspend fun retryPending(): Boolean {
        for (key in pending.keys(HealthRecordKind.WEIGHT)) {
            val date =
                try {
                    LocalDate.parse(key)
                } catch (_: DateTimeParseException) {
                    null
                }
            if (date == null) {
                pending.remove(HealthRecordKind.WEIGHT, key)
            } else if (!push(date)) {
                return false
            }
        }
        return true
    }

    /** Writes the day's weigh-in as it is now, or deletes the record when there is none; false when Health Connect is unavailable. */
    private suspend fun push(date: LocalDate): Boolean =
        try {
            val entry = local.weights.first().firstOrNull { it.date == date }
            if (entry != null) health.write(entry) else health.delete(date)
            pending.remove(HealthRecordKind.WEIGHT, date.toString())
            true
        } catch (_: SinkRevokedException) {
            settings.update { it.copy(healthWeight = false) }
            pending.clear(HealthRecordKind.WEIGHT)
            false
        } catch (_: HealthUnavailableException) {
            // Refused although granted: the switch stays on and the day waits for the next sync.
            pending.add(HealthRecordKind.WEIGHT, date.toString())
            false
        }

    companion object {
        const val SYNC_DAYS = 90L
    }
}
