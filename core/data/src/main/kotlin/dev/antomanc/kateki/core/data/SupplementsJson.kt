package dev.antomanc.kateki.core.data

import dev.antomanc.kateki.core.model.Nutrient
import dev.antomanc.kateki.core.model.Supplement
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** A supplement on disk and in backups: nutrient keys and ISO weekdays, so the model can change freely. */
@Serializable
internal data class SupplementJson(
    val id: Long,
    val name: String,
    val doses: Map<String, Double>,
    /** ISO day numbers (1 = Monday); empty means every day. */
    val days: List<Int> = emptyList(),
    val since: String,
    /** The last day taken; null while it still is. */
    val until: String? = null,
)

internal fun Supplement.toJson() =
    SupplementJson(
        id = id,
        name = name,
        doses = doses.entries.associate { it.key.key to it.value },
        days = days.map { it.value }.sorted(),
        since = since.toString(),
        until = until?.toString(),
    )

/**
 * Null when the row cannot be read as it was meant (a date or a weekday this version does not
 * know), rather than guessing a schedule; nutrients this version does not know are dropped.
 */
internal fun SupplementJson.toModel(): Supplement? {
    val weekdays = days.map { day -> DayOfWeek.entries.getOrNull(day - 1) ?: return null }.toSet()
    return try {
        Supplement(
            id = id,
            name = name,
            doses = doses.entries.mapNotNull { (key, amount) -> Nutrient.fromKey(key)?.let { it to amount } }.toMap(),
            days = weekdays,
            since = LocalDate.parse(since),
            until = until?.let(LocalDate::parse),
        )
    } catch (_: DateTimeParseException) {
        null
    }
}

private val SupplementList = ListSerializer(SupplementJson.serializer())
private val SupplementFormat = Json { ignoreUnknownKeys = true }

internal fun encodeSupplements(supplements: List<Supplement>): String =
    SupplementFormat.encodeToString(SupplementList, supplements.map { it.toJson() })

/** The stored list; a value this version cannot read gives none rather than failing settings. */
internal fun decodeSupplements(json: String?): List<Supplement> {
    if (json == null) return emptyList()
    return try {
        SupplementFormat.decodeFromString(SupplementList, json).mapNotNull { it.toModel() }
    } catch (_: SerializationException) {
        emptyList()
    } catch (_: IllegalArgumentException) {
        emptyList()
    }
}
