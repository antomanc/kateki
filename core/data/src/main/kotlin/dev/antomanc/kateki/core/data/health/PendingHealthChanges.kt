package dev.antomanc.kateki.core.data.health

import dev.antomanc.kateki.core.data.db.HealthPendingDao
import dev.antomanc.kateki.core.data.db.KatekiDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** What a pending change brings back in line: a meal's record (by meal id) or a day's weigh-in (by ISO date). */
enum class HealthRecordKind { MEAL, WEIGHT }

/**
 * The records Health Connect could not be told about while it was unavailable. Each entry only
 * names the record: replaying it reads the local state as it is then and writes or deletes the
 * record to match, so an entry is never stale and adding it twice is harmless.
 */
interface PendingHealthChanges {
    suspend fun add(
        kind: HealthRecordKind,
        key: String,
    )

    suspend fun remove(
        kind: HealthRecordKind,
        key: String,
    )

    suspend fun keys(kind: HealthRecordKind): List<String>

    /** Forgets every change of [kind]: its switch is off, so there is nothing to bring in line. */
    suspend fun clear(kind: HealthRecordKind)
}

class RoomPendingHealthChanges(
    database: KatekiDatabase,
) : PendingHealthChanges {
    private val dao: HealthPendingDao = database.healthPending()

    override suspend fun add(
        kind: HealthRecordKind,
        key: String,
    ) = dao.insert(kind, key)

    override suspend fun remove(
        kind: HealthRecordKind,
        key: String,
    ) = dao.delete(kind, key)

    override suspend fun keys(kind: HealthRecordKind): List<String> = dao.keys(kind)

    override suspend fun clear(kind: HealthRecordKind) = dao.clear(kind)
}

/** For tests and previews. */
class InMemoryPendingHealthChanges : PendingHealthChanges {
    private val state = MutableStateFlow(emptyList<Pair<HealthRecordKind, String>>())

    override suspend fun add(
        kind: HealthRecordKind,
        key: String,
    ) = state.update { if (kind to key in it) it else it + (kind to key) }

    override suspend fun remove(
        kind: HealthRecordKind,
        key: String,
    ) = state.update { it - (kind to key) }

    override suspend fun keys(kind: HealthRecordKind): List<String> = state.value.filter { it.first == kind }.map { it.second }

    override suspend fun clear(kind: HealthRecordKind) = state.update { list -> list.filterNot { it.first == kind } }
}
