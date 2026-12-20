package dev.antomanc.kateki.core.sync

import kotlinx.serialization.Serializable
import java.time.LocalDate

const val LABEL_NUTRIENTS = "label_nutrients_v1"
const val AGENT_MEMORY = "agent_memory_v1"
private const val MAX_NAME = 140
private const val MAX_NOTE = 512
private const val MAX_STOCK = 100000.0

@Serializable
data class AgentRecord(
    val section: String,
    val name: String,
    val value: String,
    val grams: Double? = null,
    val expires: String? = null,
    val packageGrams: Double? = null,
    val category: String? = null,
) {
    val key: String get() = "$section:${name.trim().lowercase()}"

    fun valid(): Boolean {
        val fields = section in setOf("alias", "preference", "pantry") && name.isNotBlank() && name.length <= MAX_NAME
        val values = value.isNotBlank() && value.length <= MAX_NOTE && category.orEmpty().length <= MAX_NAME
        val sizes = listOfNotNull(grams, packageGrams).all { it.isFinite() && it > 0 && it <= MAX_STOCK }
        val date = expires == null || runCatching { LocalDate.parse(expires) }.isSuccess
        return fields && values && sizes && date
    }

    fun encode(): String = SyncJson.encodeToString(serializer(), this)

    companion object {
        fun decode(
            raw: String,
        ): AgentRecord? = runCatching { SyncJson.decodeFromString(serializer(), raw) }.getOrNull()?.takeIf { it.valid() }
    }
}

fun Map<String, String>.applyRecord(key: String, value: String?): Map<String, String> =
    if (value ==
        null
    ) {
        this - key
    } else {
        this + (key to value)
    }
