package io.github.mgabor11.airportsmcp.di

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.ApiResult
import io.github.mgabor11.airportsmcp.api.CachedAnswer
import io.github.mgabor11.airportsmcp.api.Country
import io.github.mgabor11.airportsmcp.api.ExpiringCache
import io.github.mgabor11.airportsmcp.api.FakeClock
import io.github.mgabor11.airportsmcp.api.RateLimiter
import io.github.mgabor11.airportsmcp.api.engineAnswering
import io.github.mgabor11.airportsmcp.api.savedResponse
import io.github.mgabor11.airportsmcp.server.SERVER_NAME
import io.github.mgabor11.airportsmcp.server.SERVER_VERSION
import io.github.mgabor11.airportsmcp.tools.allToolNames
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.mock.MockEngine
import io.ktor.http.HttpHeaders
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertInstanceOf
import org.junit.jupiter.api.assertThrows
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource

private const val TEST_URL = "http://127.0.0.1:9000/api"

class ServerModuleTest {

    /** Only the real definitions. A test that calls the API has to use [replaceEngine] first. */
    private val koin = koinApplication { modules(serverModule(TEST_URL)) }.koin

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

    @Test
    fun `when API client sends a request then it uses the given address and says who it is`() = runBlocking {
        // Given
        val engine = replaceEngine()

        // When
        koin.get<AirportsApi>().findCountry("HU")

        // Then
        val actualRequest = engine.requestHistory.single()
        assertEquals("$TEST_URL/countries/HU", actualRequest.url.toString())
        assertEquals("$SERVER_NAME/$SERVER_VERSION", actualRequest.headers[HttpHeaders.UserAgent])
    }

    @Test
    fun `when answer is in the cache then the client uses it until the clock says it expired`() = runBlocking<Unit> {
        // Given
        val engine = replaceEngine()
        val clock = FakeClock()
        koin.loadModules(listOf(module { single<Clock> { clock } }))
        val api = koin.get<AirportsApi>()
        koin.get<ExpiringCache<String, CachedAnswer>>()
            .put("$TEST_URL/countries/HU", CachedAnswer.NotFound, lifetime = 10.minutes)

        // When
        val actualBefore = api.findCountry("HU")
        val actualRequestsBefore = engine.requestHistory.size
        clock.advance(10.minutes)
        val actualAfter = api.findCountry("HU")

        // Then
        assertEquals(ApiResult.NotFound, actualBefore)
        assertEquals(0, actualRequestsBefore)
        assertInstanceOf<ApiResult.Success<Country>>(actualAfter)
    }

    @Test
    fun `when limiter pauses then the client waits until the time source says it is over`() = runBlocking<Unit> {
        // Given
        replaceEngine()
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
        assertInstanceOf<ApiResult.Success<Country>>(actualAfter)
    }

    @Test
    fun `when Koin closes then the API client is closed too`() {
        // Given
        replaceEngine()
        val api = koin.get<AirportsApi>()

        // When
        koin.close()

        // Then
        // An open client would return an answer.
        assertThrows<CancellationException> { runBlocking { api.findCountry("HU") } }
    }

    /** Answers every request with a country, so that no test reaches the network. A later definition wins. */
    private fun replaceEngine(): MockEngine {
        val engine = engineAnswering(savedResponse("country-hu.json"))
        koin.loadModules(listOf(module { single<HttpClientEngine> { engine } }))
        return engine
    }
}
