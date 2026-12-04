package dev.antomanc.kateki.core.model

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
