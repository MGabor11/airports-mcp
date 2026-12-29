package io.github.mgabor11.airportsmcp.api

import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

/** With a full page of 100 airports in every entry, this is about 30 to 60 MB. One airport is only a few KB. */
private const val MAX_ENTRIES = 500

/**
 * Remembers values in memory, each for its own time. When it is full, the entry that nobody used for the longest time
 * makes room.
 *
 * It asks the [clock] on the wall and not a stopwatch, which can stand still while a laptop sleeps. An entry would then
 * live for days longer than it should.
 */
internal class ExpiringCache<K : Any, V : Any>(
    maxEntries: Int = MAX_ENTRIES,
    private val clock: Clock = Clock.System,
) {
    private class Entry<V>(val value: V, val expiry: Instant)

    /** In access order: every read or write moves an entry to the end, so the first one is the least recently used. */
    private val entries = object : LinkedHashMap<K, Entry<V>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<K, Entry<V>>): Boolean = size > maxEntries
    }

    // Even a read changes the order, so it needs the lock too. Nothing suspends inside, so a plain lock is enough.
    fun get(key: K): V? = synchronized(entries) {
        val entry = entries[key]
        if (entry != null && entry.expiry <= clock.now()) {
            entries.remove(key)
            null
        } else {
            entry?.value
        }
    }

    fun put(key: K, value: V, lifetime: Duration) {
        synchronized(entries) { entries[key] = Entry(value, clock.now() + lifetime) }
    }
}
