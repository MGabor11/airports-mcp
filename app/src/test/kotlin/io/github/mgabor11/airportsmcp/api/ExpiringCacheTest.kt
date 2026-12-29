package io.github.mgabor11.airportsmcp.api

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

class ExpiringCacheTest {

    private val clock = FakeClock()

    @Test
    fun `when key was never stored then return null`() {
        // Given
        val cache = ExpiringCache<String, String>(clock = clock)

        // When
        val actualValue = cache.get("BUD")

        // Then
        assertNull(actualValue)
    }

    @Test
    fun `when entry has a moment left then return its value`() {
        // Given
        val cache = ExpiringCache<String, String>(clock = clock)
        cache.put("BUD", "Budapest", lifetime = 1.hours)
        clock.advance(1.hours - 1.milliseconds)

        // When
        val actualValue = cache.get("BUD")

        // Then
        assertEquals("Budapest", actualValue)
    }

    @Test
    fun `when lifetime of an entry has passed then return null`() {
        // Given
        val cache = ExpiringCache<String, String>(clock = clock)
        cache.put("BUD", "Budapest", lifetime = 1.hours)
        clock.advance(1.hours)

        // When
        val actualValue = cache.get("BUD")

        // Then
        assertNull(actualValue)
    }

    @Test
    fun `when entries have different lifetimes then each expires at its own time`() {
        // Given
        val cache = ExpiringCache<String, String>(clock = clock)
        cache.put("short", "1", lifetime = 10.minutes)
        cache.put("long", "2", lifetime = 1.hours)
        clock.advance(10.minutes)

        // When
        val actualValues = listOf(cache.get("short"), cache.get("long"))

        // Then
        assertEquals(listOf(null, "2"), actualValues)
    }

    @Test
    fun `when entry is read then its lifetime does not start again`() {
        // Given
        val cache = ExpiringCache<String, String>(clock = clock)
        cache.put("BUD", "Budapest", lifetime = 1.hours)
        clock.advance(40.minutes)
        cache.get("BUD")
        clock.advance(40.minutes)

        // When
        val actualValue = cache.get("BUD")

        // Then
        assertNull(actualValue)
    }

    @Test
    fun `when key is stored again then return the new value for the new lifetime`() {
        // Given
        val cache = ExpiringCache<String, String>(clock = clock)
        cache.put("BUD", "old", lifetime = 1.hours)
        clock.advance(40.minutes)
        cache.put("BUD", "new", lifetime = 1.hours)
        clock.advance(40.minutes)

        // When
        val actualValue = cache.get("BUD")

        // Then
        assertEquals("new", actualValue)
    }

    @Test
    fun `when cache is full then drop only the least recently used entry`() {
        // Given
        val cache = ExpiringCache<String, String>(maxEntries = 2, clock = clock)
        cache.put("BUD", "1", lifetime = 1.hours)
        cache.put("LHR", "2", lifetime = 1.hours)
        cache.get("BUD")

        // When
        cache.put("JFK", "3", lifetime = 1.hours)

        // Then
        assertEquals(listOf("1", null, "3"), listOf("BUD", "LHR", "JFK").map { cache.get(it) })
    }
}
