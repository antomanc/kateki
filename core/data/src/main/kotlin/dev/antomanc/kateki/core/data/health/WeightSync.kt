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
 * [SYNC_DAYS] days back in, and on a day with two weigh-ins the later one wins.
 */
class SyncedWeightRepository(
    private val local: WeightRepository,
    private val health: HealthWeights,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    private val clock: Clock,
) : WeightRepository {
    private val mutex = Mutex()
    private val syncing = AtomicBoolean(false)

    override val weights: Flow<List<WeightEntry>> = local.weights

    override suspend fun log(
        date: LocalDate,
        weightKg: Double,
    ) {
        local.log(date, weightKg)
        mirror {
            local.weights
                .first()
                .firstOrNull { it.date == date }
                ?.let { health.write(it) }
        }
    }

    override suspend fun put(entry: WeightEntry) = local.put(entry)

    override suspend fun delete(date: LocalDate) {
        local.delete(date)
        mirror { health.delete(date) }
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
            if (!settings.settings.first().healthWeight) return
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
    }

    private fun mirror(block: suspend () -> Unit) {
        scope.launch {
            mutex.withLock {
                if (!settings.settings.first().healthWeight) return@withLock
                try {
                    block()
                } catch (_: SinkRevokedException) {
                    settings.update { it.copy(healthWeight = false) }
                } catch (_: HealthUnavailableException) {
                    // Refused although granted: this change stays local, the switch stays on.
                }
            }
        }
    }

    companion object {
        const val SYNC_DAYS = 90L
    }
}
