package io.github.mgabor11.airportsmcp.api

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

private const val AIRPORT = "airports/*"

class RateLimiterTest {

    private val timeSource = TestTimeSource()
    private val limiter = RateLimiter(timeSource)

    @Test
    fun `when route has room then let exactly 150 requests through`() {
        // When
        val actualWaits = List(151) { limiter.tryAcquire(AIRPORT) }

        // Then
        assertEquals(List(150) { Duration.ZERO } + RATE_WINDOW, actualWaits)
    }

    @Test
    fun `when one route is full then another route still has room`() {
        // Given
        repeat(150) { limiter.tryAcquire(AIRPORT) }

        // When
        val actualWait = limiter.tryAcquire("countries/*")

        // Then
        assertEquals(Duration.ZERO, actualWait)
    }

    @Test
    fun `when 300 requests went to several routes then a new route has to wait too`() {
        // Given
        repeat(100) { listOf("airports", "countries", "regions").forEach(limiter::tryAcquire) }

        // When
        val actualWait = limiter.tryAcquire(AIRPORT)

        // Then
        assertEquals(RATE_WINDOW, actualWait)
    }

    @Test
    fun `when oldest request no longer counts then there is room for one`() {
        // Given
        limiter.tryAcquire(AIRPORT)
        timeSource += 20.seconds
        repeat(149) { limiter.tryAcquire(AIRPORT) }
        timeSource += RATE_WINDOW - 20.seconds

        // When
        val actualWaits = List(2) { limiter.tryAcquire(AIRPORT) }

        // Then
        assertEquals(listOf(Duration.ZERO, 20.seconds), actualWaits)
    }

    @ParameterizedTest(name = "a pause of {0} takes {1}")
    @ArgumentsSource(PauseArgumentsProvider::class)
    fun `when paused then hold back every route for that long`(milliseconds: Long, expectedMilliseconds: Long) {
        // When
        val actualPause = limiter.pause(milliseconds.milliseconds)

        // Then
        val expectedPause = expectedMilliseconds.milliseconds
        assertEquals(expectedPause, actualPause)
        assertEquals(expectedPause, limiter.tryAcquire(AIRPORT))
        timeSource += expectedPause
        assertEquals(Duration.ZERO, limiter.tryAcquire(AIRPORT))
    }

    @Test
    fun `when a shorter pause follows then the longer one stays`() {
        // Given
        limiter.pause(30.seconds)

        // When
        limiter.pause(5.seconds)

        // Then
        assertEquals(30.seconds, limiter.tryAcquire(AIRPORT))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `when many callers run in parallel then no minute has more requests than allowed`() = runTest {
        // Given
        val limiter = RateLimiter(testTimeSource)
        val sent = mutableListOf<Pair<Long, String>>()

        // When
        repeat(1000) { number ->
            launch {
                // Half of them start together, and the others follow one by one.
                delay(100.milliseconds * (number - 500).coerceAtLeast(0))
                val route = if (number % 4 == 0) "countries" else AIRPORT
                while (true) {
                    val wait = limiter.tryAcquire(route)
                    if (wait == Duration.ZERO) break
                    delay(wait)
                }
                sent += currentTime to route
            }
        }
        testScheduler.advanceUntilIdle()

        // Then
        assertEquals(1000, sent.size)
        // The fullest minute always starts with a request.
        sent.map { it.first }.distinct().forEach { start ->
            val minute = sent.filter { it.first in start..<start + 1.minutes.inWholeMilliseconds }
            assertTrue(minute.size <= 300, "${minute.size} requests in the minute from $start")
            minute.groupingBy { it.second }.eachCount().forEach { (route, count) ->
                assertTrue(count <= 150, "$count requests to $route in the minute from $start")
            }
        }
    }
}

/** In milliseconds, because a Duration is a value class, which JUnit can't pass to a parameter. */
class PauseArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(0L, 1_000L),
        Arguments.of(1_000L, 1_000L),
        Arguments.of(7_000L, 7_000L),
        Arguments.of(60_000L, 60_000L),
        Arguments.of(61_000L, 60_000L),
        Arguments.of(365.days.inWholeMilliseconds, 60_000L),
    )
}
