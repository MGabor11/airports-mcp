package io.github.mgabor11.airportsmcp.api

import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The limits that airportsapi.com publishes, per minute. */
internal const val MAX_REQUESTS_PER_ROUTE = 150
internal const val MAX_REQUESTS_IN_TOTAL = 300

/** A second more than the minute of the API, because one request can take longer to get there than the next. */
internal val RATE_WINDOW = 61.seconds

/** Keeps a strange answer of the API from stopping this server for hours. */
internal val MAX_PAUSE = 1.minutes

/**
 * Counts the requests of the last minute, and says when there is room for another one. It never waits itself. So it
 * holds its lock only for a moment, and a caller that is cancelled while waiting leaves nothing behind.
 */
internal class RateLimiter(private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic) {

    private class SentRequest(val route: String, val expiry: ComparableTimeMark)

    /** The oldest one comes first. */
    private val recent = ArrayDeque<SentRequest>()

    private var pausedUntil = timeSource.markNow()

    /**
     * Returns zero if a request to the [route] may be sent now, and counts it. Otherwise returns how long to wait
     * before asking again. Another caller can be faster, so that is no promise.
     */
    fun tryAcquire(route: String): Duration = synchronized(recent) {
        val now = timeSource.markNow()
        while (recent.isNotEmpty() && recent.first().expiry <= now) recent.removeFirst()

        val sameRoute = recent.filter { it.route == route }
        val freeAt = listOfNotNull(
            pausedUntil,
            // There is room again when the oldest request no longer counts.
            recent.takeIf { it.size >= MAX_REQUESTS_IN_TOTAL }?.first()?.expiry,
            sameRoute.takeIf { it.size >= MAX_REQUESTS_PER_ROUTE }?.first()?.expiry,
        ).max()

        val wait = (freeAt - now).coerceAtLeast(Duration.ZERO)
        if (wait == Duration.ZERO) recent += SentRequest(route, now + RATE_WINDOW)
        wait
    }

    /**
     * Holds back every request for the [duration], because the API doesn't say which of its limits was reached. Returns
     * the time it really takes: at least a second and at most [MAX_PAUSE].
     */
    fun pause(duration: Duration): Duration = synchronized(recent) {
        val pause = duration.coerceIn(1.seconds, MAX_PAUSE)
        // A shorter pause must not end a longer one.
        pausedUntil = maxOf(pausedUntil, timeSource.markNow() + pause)
        pause
    }
}
