package dev.antomanc.kateki.core.data.health

import android.os.RemoteException
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import dev.antomanc.kateki.core.model.WeightEntry
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * Weight records in Health Connect. Kateki's own carry the client record id `weight-<date>`,
 * so a later weigh-in the same day replaces the record; reading skips records from [packageName].
 */
class HealthConnectWeights(
    private val client: () -> HealthConnectClient,
    private val clock: Clock,
    private val packageName: String,
) : HealthWeights {
    override suspend fun read(from: LocalDate): List<WeightEntry> =
        guarded {
            val zone = clock.zone
            val entries = mutableListOf<WeightEntry>()
            var pageToken: String? = null
            do {
                val response =
                    client().readRecords(
                        ReadRecordsRequest(
                            recordType = WeightRecord::class,
                            timeRangeFilter = TimeRangeFilter.after(from.atStartOfDay(zone).toInstant()),
                            pageSize = PAGE_SIZE,
                            pageToken = pageToken,
                        ),
                    )
                response.records
                    .filter { it.metadata.dataOrigin.packageName != packageName }
                    .mapTo(entries) { record ->
                        WeightEntry(
                            date = record.time.atZone(zone).toLocalDate(),
                            weightKg = record.weight.inKilograms,
                            timestampMs = record.time.toEpochMilli(),
                        )
                    }
                pageToken = response.pageToken
            } while (pageToken != null)
            entries
        }

    override suspend fun write(entry: WeightEntry) {
        val time = Instant.ofEpochMilli(entry.timestampMs)
        val record =
            WeightRecord(
                time = time,
                zoneOffset = clock.zone.rules.getOffset(time),
                weight = Mass.kilograms(entry.weightKg),
                metadata = Metadata.manualEntry(clientRecordId = recordId(entry.date), clientRecordVersion = entry.timestampMs),
            )
        guarded { client().insertRecords(listOf(record)) }
    }

    override suspend fun delete(date: LocalDate) {
        guarded { client().deleteRecords(WeightRecord::class, emptyList(), listOf(recordId(date))) }
    }

    /**
     * A refusal turns the switch off only when a permission is really gone: Health Connect also
     * refuses reads from the background (a widget update or the estimate queue can start the app).
     */
    private suspend fun <T> guarded(block: suspend () -> T): T =
        try {
            block()
        } catch (e: SecurityException) {
            val granted = grantedOrNull()
            if (granted != null && !granted.containsAll(PERMISSIONS)) throw SinkRevokedException(e)
            throw HealthUnavailableException(e)
        }

    /** The granted permissions, or null when Health Connect cannot say right now. */
    private suspend fun grantedOrNull(): Set<String>? =
        try {
            client().permissionController.getGrantedPermissions()
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: RemoteException) {
            null
        }

    private fun recordId(date: LocalDate) = "weight-$date"

    companion object {
        private const val PAGE_SIZE = 1000

        /** Read and write body weight; nothing else is ever read. */
        val PERMISSIONS: Set<String> =
            setOf(
                HealthPermission.getReadPermission(WeightRecord::class),
                HealthPermission.getWritePermission(WeightRecord::class),
            )
    }
}
