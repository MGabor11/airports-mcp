package io.github.mgabor11.airportsmcp.api

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlinx.io.IOException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertInstanceOf
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.provider.ValueSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.concurrent.atomic.AtomicInteger
import java.util.stream.Stream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * How [AirportsApi] uses its cache and its limits. The waits pass in virtual time, so no test really waits, and the
 * cache has a clock of its own.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AirportsApiLimitsTest {

    private val clock = FakeClock()
    private val airport = savedResponse("airport-lhbp.json")

    @Test
    fun `when same airport is asked for twice then send one request`() = runTest {
        // Given
        val engine = engineAnswering(airport)

        // When
        val actualResults = api(engine).use { api -> List(2) { api.findAirport("BUD") } }

        // Then
        assertEquals(1, engine.requestHistory.size)
        assertInstanceOf<ApiResult.Success<Airport>>(actualResults[0])
        assertEquals(actualResults[0], actualResults[1])
    }

    @Test
    fun `when a day has passed then ask for the airport again`() = runTest {
        // Given
        val engine = engineAnswering(airport)
        val actualCounts = mutableListOf<Int>()

        // When
        api(engine).use { api ->
            api.findAirport("BUD")
            clock.advance(24.hours - 1.milliseconds)
            api.findAirport("BUD")
            actualCounts += engine.requestHistory.size
            clock.advance(1.milliseconds)
            api.findAirport("BUD")
            actualCounts += engine.requestHistory.size
        }

        // Then
        assertEquals(listOf(1, 2), actualCounts)
    }

    @Test
    fun `when requests differ then don't answer one with the other`() = runTest {
        // Given
        val engine = engineAnswering("""{"data":[],"meta":{}}""")
        val page = PageRequest(limit = 30)

        // When
        api(engine).use { api ->
            // The second time, all of them come from the cache.
            repeat(2) {
                api.searchAirports(AirportFilter(), page)
                api.searchAirports(AirportFilter(name = "london"), page)
                api.searchAirports(AirportFilter(country = "HU"), page)
                api.searchAirports(AirportFilter(), page.copy(limit = 31))
                api.listCountries(name = null, continent = null, page)
            }
        }

        // Then
        assertEquals(5, engine.requestHistory.size)
    }

    @Test
    fun `when airport does not exist then remember that for 10 minutes`() = runTest {
        // Given
        val engine = engineAnswering(body = "", status = HttpStatusCode.NotFound)
        val actualCounts = mutableListOf<Int>()

        // When
        val actualResults = api(engine).use { api ->
            val first = api.findAirport("ZZZZ")
            clock.advance(10.minutes - 1.milliseconds)
            val second = api.findAirport("ZZZZ")
            actualCounts += engine.requestHistory.size
            clock.advance(1.milliseconds)
            api.findAirport("ZZZZ")
            actualCounts += engine.requestHistory.size
            listOf(first, second)
        }

        // Then
        assertEquals(listOf(1, 2), actualCounts)
        assertEquals(List(2) { ApiResult.NotFound }, actualResults)
    }

    @ParameterizedTest(name = "status {0}")
    @ValueSource(ints = [400, 500, 503])
    fun `when API answers with an error then ask again the next time`(status: Int) = runTest {
        // Given
        val engine = engineFailingOnce { respond("", HttpStatusCode.fromValue(status)) }

        // When
        val actualResults = api(engine).use { api -> List(2) { api.findAirport("BUD") } }

        // Then
        assertInstanceOf<ApiResult.Failure>(actualResults[0])
        assertInstanceOf<ApiResult.Success<Airport>>(actualResults[1])
    }

    @Test
    fun `when body is unreadable then ask again the next time`() = runTest {
        // Given
        val engine = engineFailingOnce { respond("<html>") }

        // When
        val actualResults = api(engine).use { api -> List(2) { api.findAirport("BUD") } }

        // Then
        assertEquals(ApiResult.Unavailable, actualResults[0])
        assertInstanceOf<ApiResult.Success<Airport>>(actualResults[1])
    }

    @Test
    fun `when connection fails then ask again the next time`() = runTest {
        // Given
        val engine = engineFailingOnce { throw IOException("Connection refused") }

        // When
        val actualResults = api(engine).use { api -> List(2) { api.findAirport("BUD") } }

        // Then
        assertEquals(ApiResult.Unavailable, actualResults[0])
        assertInstanceOf<ApiResult.Success<Airport>>(actualResults[1])
    }

    @Test
    fun `when cursor is invalid then don't remember the answer`() = runTest {
        // Given
        val engine = engineAnswering("""{"data":[],"meta":{}}""")
        val page = PageRequest(limit = 30, cursor = "abc")

        // When
        val actualResults = api(engine).use { api -> List(2) { api.searchAirports(AirportFilter(), page) } }

        // Then
        assertEquals(List(2) { ApiResult.InvalidCursor }, actualResults)
        assertEquals(2, engine.requestHistory.size)
    }

    @Test
    fun `when API asks for a short wait then try again after it`() = runTest {
        // Given
        val engine = engineFailingOnce { respond("", HttpStatusCode.TooManyRequests, retryAfter("7")) }

        // When
        val actualResult = api(engine).use { it.findAirport("BUD") }

        // Then
        assertInstanceOf<ApiResult.Success<Airport>>(actualResult)
        assertEquals(2, engine.requestHistory.size)
        assertEquals(7.seconds, currentTime.milliseconds)
    }

    @Test
    fun `when API refuses the second try too then give up`() = runTest {
        // Given
        val engine = MockEngine { respond("", HttpStatusCode.TooManyRequests, retryAfter("3")) }

        // When
        val actualResult = api(engine).use { it.findAirport("BUD") }

        // Then
        assertEquals(ApiResult.RateLimited(3.seconds), actualResult)
        assertEquals(2, engine.requestHistory.size)
    }

    @Test
    fun `when API asks for a long wait then give up at once and send nothing in the meantime`() = runTest {
        // Given
        val engine = MockEngine { respond("", HttpStatusCode.TooManyRequests, retryAfter("40")) }

        // When
        val actualResults = api(engine).use { api -> listOf(api.findAirport("BUD"), api.findCountry("HU")) }

        // Then
        assertEquals(List(2) { ApiResult.RateLimited(40.seconds) }, actualResults)
        assertEquals(1, engine.requestHistory.size)
        assertEquals(Duration.ZERO, currentTime.milliseconds)
    }

    @Test
    fun `when API holds requests back then still answer from the cache`() = runTest {
        // Given
        val requestCount = AtomicInteger()
        val engine = MockEngine {
            if (requestCount.incrementAndGet() == 1) {
                respond(airport)
            } else {
                respond("", HttpStatusCode.TooManyRequests, retryAfter("40"))
            }
        }

        // When
        val actualResult = api(engine).use { api ->
            api.findAirport("BUD")
            api.findAirport("LHR")
            api.findAirport("BUD")
        }

        // Then
        assertInstanceOf<ApiResult.Success<Airport>>(actualResult)
    }

    @ParameterizedTest(name = "Retry-After: {0}")
    @ValueSource(strings = ["", "soon", "-5", "1.5", "Fri, 01 Jan 2027 00:00:00 GMT", "99999999999999999999"])
    fun `when Retry-After is not a number of seconds then give up at once and wait a minute`(header: String) = runTest {
        // Given
        val engine = MockEngine { respond("", HttpStatusCode.TooManyRequests, retryAfter(header)) }

        // When
        val actualResult = api(engine).use { it.findAirport("BUD") }

        // Then
        assertEquals(ApiResult.RateLimited(1.minutes), actualResult)
        assertEquals(1, engine.requestHistory.size)
    }

    @Test
    fun `when API does not say how long to wait then send nothing for a minute`() = runTest {
        // Given
        val engine = engineFailingOnce { respond("", HttpStatusCode.TooManyRequests) }
        val actualCounts = mutableListOf<Int>()

        // When
        val actualResults = api(engine).use { api ->
            val refused = List(2) { api.findAirport("BUD") }
            actualCounts += engine.requestHistory.size
            testScheduler.advanceTimeBy(1.minutes)
            val answered = api.findAirport("BUD")
            actualCounts += engine.requestHistory.size
            refused + answered
        }

        // Then
        assertEquals(List(2) { ApiResult.RateLimited(1.minutes) }, actualResults.take(2))
        assertInstanceOf<ApiResult.Success<Airport>>(actualResults[2])
        assertEquals(listOf(1, 2), actualCounts)
    }

    @ParameterizedTest(name = "{0}")
    @ArgumentsSource(RouteArgumentsProvider::class)
    internal fun `when a route is full then hold back the calls that belong to it`(
        route: String,
        call: suspend (AirportsApi) -> ApiResult<*>,
    ) = runTest {
        // Given
        val limiter = RateLimiter(testTimeSource)
        repeat(MAX_REQUESTS_PER_ROUTE) { limiter.tryAcquire(route) }
        val engine = engineAnswering(body = "", status = HttpStatusCode.NotFound)

        // When
        val actualResult = api(engine, limiter).use { call(it) }

        // Then
        assertEquals(ApiResult.RateLimited(RATE_WINDOW), actualResult)
        assertEquals(0, engine.requestHistory.size)
    }

    @Test
    fun `when too many calls run in parallel then refuse those above the limit of the route`() = runTest {
        // Given
        val engine = engineAnswering(airport)

        // When
        val actualResults = api(engine).use { api ->
            List(160) { async { api.findAirport("AA-$it") } }.awaitAll()
        }

        // Then
        assertEquals(150, engine.requestHistory.size)
        assertEquals(List(10) { ApiResult.RateLimited(RATE_WINDOW) }, actualResults.filter { it is ApiResult.Failure })
    }

    @Test
    fun `when room comes back soon then wait for it`() = runTest {
        // Given
        val limiter = RateLimiter(testTimeSource)
        repeat(MAX_REQUESTS_PER_ROUTE) { limiter.tryAcquire("airports/*") }
        testScheduler.advanceTimeBy(RATE_WINDOW - 10.seconds)
        val startTime = currentTime

        // When
        val actualResult = api(engineAnswering(airport), limiter).use { it.findAirport("BUD") }

        // Then
        assertInstanceOf<ApiResult.Success<Airport>>(actualResult)
        assertEquals(10.seconds, (currentTime - startTime).milliseconds)
    }

    @Test
    fun `when two waits together are too long then give up before the second one`() = runTest {
        // Given
        val limiter = RateLimiter(testTimeSource)
        limiter.pause(6.seconds)
        val engine = MockEngine { respond("", HttpStatusCode.TooManyRequests, retryAfter("5")) }

        // When
        val actualResult = api(engine, limiter).use { it.findAirport("BUD") }

        // Then
        assertEquals(ApiResult.RateLimited(5.seconds), actualResult)
        assertEquals(1, engine.requestHistory.size)
        assertEquals(6.seconds, currentTime.milliseconds)
    }

    @Test
    fun `when caller is cancelled while it waits then send nothing`() = runTest {
        // Given
        val limiter = RateLimiter(testTimeSource)
        limiter.pause(5.seconds)
        val engine = engineAnswering(airport)
        val api = api(engine, limiter)
        var actualResult: ApiResult<Airport>? = null
        val caller = launch { actualResult = api.findAirport("BUD") }
        runCurrent()

        // When
        caller.cancelAndJoin()
        testScheduler.advanceTimeBy(1.minutes)

        // Then
        assertNull(actualResult)
        assertEquals(0, engine.requestHistory.size)
        api.close()
    }

    private fun TestScope.api(engine: MockEngine, limiter: RateLimiter = RateLimiter(testTimeSource)) =
        AirportsApi(engine, TEST_USER_AGENT, cache = ExpiringCache(clock = clock), limiter = limiter)

    /** Answers the first request with [failure], and every later one with an airport. */
    private fun engineFailingOnce(
        failure: MockRequestHandleScope.() -> HttpResponseData,
    ): MockEngine {
        val requestCount = AtomicInteger()
        return MockEngine { if (requestCount.incrementAndGet() == 1) failure() else respond(airport) }
    }

    private fun retryAfter(value: String): Headers = headersOf(HttpHeaders.RetryAfter, value)
}

/** Every kind of request, with the route the API counts it under (measured in December 2026). */
internal class RouteArgumentsProvider : ArgumentsProvider {

    private val page = PageRequest(limit = 30)

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        route("airports/*") { it.findAirport("BUD") },
        route("airports") { it.searchAirports(AirportFilter(), page) },
        route("countries/*/airports") { it.searchAirports(AirportFilter(country = "HU"), page) },
        route("regions/*/airports") { it.searchAirports(AirportFilter(region = "HU-BU"), page) },
        route("countries/*") { it.findCountry("HU") },
        route("countries") { it.listCountries(name = null, continent = null, page) },
        route("regions/*") { it.findRegion("HU-BU") },
        route("regions") { it.listRegions(country = null, name = null, page) },
        route("countries/*/regions") { it.listRegions(country = "HU", name = null, page) },
    )

    private fun route(name: String, call: suspend (AirportsApi) -> ApiResult<*>): Arguments = Arguments.of(name, call)
}
