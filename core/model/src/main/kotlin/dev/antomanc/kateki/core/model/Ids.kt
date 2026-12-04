package dev.antomanc.kateki.core.model

import java.time.Clock
import java.util.concurrent.atomic.AtomicLong

/** Hands out unique ids for meals, items and presets. */
fun interface IdSource {
    fun next(): Long
}

class SequentialIds(
    start: Long = 1,
) : IdSource {
    private val counter = AtomicLong(start)

    override fun next(): Long = counter.getAndIncrement()
}

/**
 * Ids that stay unique across app restarts without reading the database first: the counter
 * starts at the launch time in milliseconds × 1000, so a later launch starts past every id an
 * earlier one could have handed out (unless it made a thousand ids per millisecond).
 */
class TimeSeededIds(
    clock: Clock,
) : IdSource {
    private val counter = AtomicLong(clock.millis() * PER_MILLISECOND)

    override fun next(): Long = counter.getAndIncrement()

    private companion object {
        const val PER_MILLISECOND = 1000L
    }
}
