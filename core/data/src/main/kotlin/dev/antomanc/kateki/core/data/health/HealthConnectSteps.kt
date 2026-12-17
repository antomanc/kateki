package dev.antomanc.kateki.core.data.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.time.TimeRangeFilter
import dev.antomanc.kateki.core.data.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate
import java.time.Period

/** Foreground only. Aggregate on the provider to respect source priority and avoid duplicate steps. */
class HealthConnectSteps(
    private val client: () -> HealthConnectClient,
    private val clock: Clock,
) {
    private val guard = HealthConnectGuard(PERMISSIONS) { client().permissionController.getGrantedPermissions() }
    private val counts = MutableStateFlow<Map<LocalDate, Long>>(emptyMap())
    val daily = counts.asStateFlow()

    suspend fun whileResumed(settings: SettingsRepository) {
        settings.settings.map { it.healthSteps }.distinctUntilChanged().collectLatest { enabled ->
            counts.value = if (enabled) read(settings) else emptyMap()
        }
    }

    private suspend fun read(settings: SettingsRepository): Map<LocalDate, Long> =
        try {
            guard.call {
                val today = LocalDate.now(clock)
                val range = TimeRangeFilter.between(today.minusDays(DAYS).atStartOfDay(), today.atStartOfDay())
                val request = AggregateGroupByPeriodRequest(setOf(StepsRecord.COUNT_TOTAL), range, Period.ofDays(1))
                client()
                    .aggregateGroupByPeriod(request)
                    .mapNotNull { bucket ->
                        bucket.result[StepsRecord.COUNT_TOTAL]?.let { bucket.startTime.toLocalDate() to it }
                    }.toMap()
            }
        } catch (_: SinkRevokedException) {
            settings.update { it.copy(healthSteps = false) }
            emptyMap()
        } catch (_: HealthUnavailableException) {
            emptyMap()
        }

    companion object {
        private const val DAYS = 28L
        val PERMISSIONS = setOf(HealthPermission.getReadPermission(StepsRecord::class))
    }
}
