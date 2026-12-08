package dev.antomanc.kateki.core.data.health

import com.google.common.truth.Truth.assertThat
import dev.antomanc.kateki.core.data.DataStoreSettingsRepository
import dev.antomanc.kateki.core.data.InMemorySettingsRepository
import dev.antomanc.kateki.core.data.InMemoryWeightRepository
import dev.antomanc.kateki.core.model.WeightEntry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class SyncedWeightRepositoryTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-04T08:00:00Z"), ZoneId.of("Europe/Rome"))
    private val today = LocalDate.of(2026, 12, 4)
    private val settings = InMemorySettingsRepository(DataStoreSettingsRepository.DEFAULTS.copy(healthWeight = true))
    private val local = InMemoryWeightRepository()
    private val calls = mutableListOf<String>()
    private var remote = emptyList<WeightEntry>()
    private var revoked = false
    private var unavailable = false
    private var readFrom: LocalDate? = null
    private val health =
        object : HealthWeights {
            override suspend fun read(from: LocalDate): List<WeightEntry> {
                if (revoked) throw SinkRevokedException(SecurityException("revoked"))
                if (unavailable) throw HealthUnavailableException(SecurityException("background read"))
                readFrom = from
                return remote
            }

            override suspend fun write(entry: WeightEntry) {
                if (revoked) throw SinkRevokedException(SecurityException("revoked"))
                if (unavailable) throw HealthUnavailableException(IllegalStateException("service gone"))
                calls += "write ${entry.date} ${entry.weightKg}"
            }

            override suspend fun delete(date: LocalDate) {
                if (unavailable) throw HealthUnavailableException(IllegalStateException("service gone"))
                calls += "delete $date"
            }
        }
    private val pending = InMemoryPendingHealthChanges()

    private fun TestScope.repo() = SyncedWeightRepository(local, health, settings, backgroundScope, clock, pending)

    @Test
    fun `weigh-ins logged here are written out, and deletions follow`() =
        runTest {
            val repo = repo()
            repo.log(today, 74.6)
            runCurrent()
            repo.delete(today)
            runCurrent()

            assertThat(calls).containsExactly("write $today 74.6", "delete $today").inOrder()
        }

    @Test
    fun `sync reads 90 days and the later weigh-in of a day wins`() =
        runTest {
            val repo = repo()
            local.put(WeightEntry(today, 75.0, timestampMs = 2_000))
            local.put(WeightEntry(today.minusDays(1), 75.4, timestampMs = 2_000))
            remote =
                listOf(
                    WeightEntry(today, 74.8, timestampMs = 1_000),
                    WeightEntry(today.minusDays(1), 75.2, timestampMs = 3_000),
                    WeightEntry(today.minusDays(2), 75.6, timestampMs = 1_000),
                    WeightEntry(today.minusDays(2), 75.5, timestampMs = 1_500),
                )

            repo.sync()

            assertThat(readFrom).isEqualTo(today.minusDays(90))
            assertThat(local.weights.first().associate { it.date to it.weightKg })
                .containsExactly(today, 75.0, today.minusDays(1), 75.2, today.minusDays(2), 75.5)
        }

    @Test
    fun `with the switch off nothing is read or written`() =
        runTest {
            settings.update { it.copy(healthWeight = false) }
            val repo = repo()
            remote = listOf(WeightEntry(today, 70.0, timestampMs = 1))
            repo.log(today, 74.6)
            runCurrent()
            repo.sync()

            assertThat(calls).isEmpty()
            assertThat(readFrom).isNull()
            assertThat(
                local.weights
                    .first()
                    .single()
                    .weightKg,
            ).isEqualTo(74.6)
        }

    @Test
    fun `a revoked permission turns the switch off`() =
        runTest {
            revoked = true
            repo().sync()

            assertThat(settings.settings.first().healthWeight).isFalse()
        }

    @Test
    fun `a refusal with the permissions still granted leaves the switch on`() =
        runTest {
            unavailable = true
            repo().sync()

            assertThat(settings.settings.first().healthWeight).isTrue()
        }

    @Test
    fun `a weigh-in Health Connect cannot take stays local and the switch stays on`() =
        runTest {
            unavailable = true
            val repo = repo()
            repo.log(today, 74.6)
            runCurrent()

            assertThat(calls).isEmpty()
            assertThat(
                local.weights
                    .first()
                    .single()
                    .weightKg,
            ).isEqualTo(74.6)
            assertThat(settings.settings.first().healthWeight).isTrue()
        }

    @Test
    fun `weigh-ins and deletions Health Connect missed are brought in line at the next sync`() =
        runTest {
            val repo = repo()
            local.put(WeightEntry(today.minusDays(1), 75.0, timestampMs = 1_000))
            unavailable = true
            repo.log(today, 74.6)
            repo.delete(today.minusDays(1))
            runCurrent()
            assertThat(pending.keys(HealthRecordKind.WEIGHT)).hasSize(2)

            unavailable = false
            repo.sync()

            assertThat(calls).containsExactly("delete ${today.minusDays(1)}", "write $today 74.6")
            assertThat(pending.keys(HealthRecordKind.WEIGHT)).isEmpty()
        }

    @Test
    fun `turning the switch off forgets what was waiting`() =
        runTest {
            val repo = repo()
            unavailable = true
            repo.log(today, 74.6)
            runCurrent()
            settings.update { it.copy(healthWeight = false) }
            unavailable = false

            repo.sync()

            assertThat(calls).isEmpty()
            assertThat(pending.keys(HealthRecordKind.WEIGHT)).isEmpty()
        }
}
