package io.github.mgabor11.airportsmcp.di

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.ApiResult
import io.github.mgabor11.airportsmcp.api.CachedAnswer
import io.github.mgabor11.airportsmcp.api.ExpiringCache
import io.github.mgabor11.airportsmcp.api.FakeClock
import io.github.mgabor11.airportsmcp.api.RateLimiter
import io.github.mgabor11.airportsmcp.tools.allToolNames
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource

/** Nothing should listen here, so even a broken test can't reach the real API. */
private const val UNUSED_URL = "http://127.0.0.1:9/api"

class ServerModuleTest {

    private val koin = koinApplication { modules(serverModule(UNUSED_URL)) }.koin

    @AfterEach
    fun close() {
        koin.close()
    }

    /** Fails if the module lacks a definition, because Koin only notices that when something asks for the object. */
    @Test
    fun `when Koin creates the server then it offers every tool`() {
        // When
        val actualServer = koin.get<Server>()

        // Then
        assertEquals(allToolNames, actualServer.tools.keys)
    }

    @Test
    fun `when objects are asked for twice then Koin gives the same ones`() {
        // Given
        val expectedApi = koin.get<AirportsApi>()
        val expectedServer = koin.get<Server>()

        // When
        val actualApi = koin.get<AirportsApi>()
        val actualServer = koin.get<Server>()

        // Then
        assertSame(expectedApi, actualApi)
        assertSame(expectedServer, actualServer)
    }

    // The next two tests fail if a definition forgets to pass on an object. Koin doesn't notice that, because the
    // parameters have default values, and the server would quietly use another cache, limiter or clock.

    @Test
    fun `when answer is in the cache then the API client uses it until the clock says it expired`() = runBlocking {
        // Given
        val clock = FakeClock()
        // A later definition of the same type wins.
        koin.loadModules(listOf(module { single<Clock> { clock } }))
        val api = koin.get<AirportsApi>()
        koin.get<ExpiringCache<String, CachedAnswer>>()
            .put("$UNUSED_URL/countries/HU", CachedAnswer.NotFound, lifetime = 10.minutes)

        // When
        val actualBefore = api.findCountry("HU")
        clock.advance(10.minutes)
        val actualAfter = api.findCountry("HU")

        // Then
        assertEquals(ApiResult.NotFound, actualBefore)
        // It had to send a request, but nothing listens there.
        assertEquals(ApiResult.Unavailable, actualAfter)
    }

    @Test
    fun `when limiter pauses then the API client waits until the time source says it is over`() = runBlocking {
        // Given
        val timeSource = TestTimeSource()
        koin.loadModules(listOf(module { single<TimeSource.WithComparableMarks> { timeSource } }))
        val api = koin.get<AirportsApi>()
        koin.get<RateLimiter>().pause(1.minutes)

        // When
        val actualBefore = api.findCountry("HU")
        timeSource += 1.minutes
        val actualAfter = api.findCountry("HU")

        // Then
        assertEquals(ApiResult.RateLimited(1.minutes), actualBefore)
        assertEquals(ApiResult.Unavailable, actualAfter)
    }

    @Test
    fun `when Koin closes then the API client is closed too`() {
        // Given
        val api = koin.get<AirportsApi>()

        // When
        koin.close()

        // Then
        // An open client would try to connect, and return a result that says it failed.
        assertThrows<CancellationException> { runBlocking { api.findAirport("BUD") } }
    }
}
