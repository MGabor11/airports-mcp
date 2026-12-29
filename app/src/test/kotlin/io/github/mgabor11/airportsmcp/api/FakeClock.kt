package io.github.mgabor11.airportsmcp.api

import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

/** A clock that only moves when a test says so. */
internal class FakeClock : Clock {
    private var now = Instant.parse("2027-01-01T00:00:00Z")

    override fun now(): Instant = now

    fun advance(duration: Duration) {
        now += duration
    }
}
