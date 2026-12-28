package io.github.mgabor11.airportsmcp.api

import io.ktor.client.engine.mock.MockEngine
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream
import kotlin.time.Duration.Companion.milliseconds

class AirportsApiTest {

    @Test
    fun `when airport exists then return it with its country and region`() = runTest {
        // Given
        val api = AirportsApi(engineAnswering(savedResponse("airport-lhbp.json")), TEST_USER_AGENT)
        val expectedAirport = Airport(
            code = "LHBP",
            name = "Budapest Liszt Ferenc International Airport",
            type = "large_airport",
            latitude = 47.43018,
            longitude = 19.262393,
            elevationFeet = 495,
            iataCode = "BUD",
            icaoCode = "LHBP",
            gpsCode = "LHBP",
            localCode = null,
            country = Place(code = "HU", name = "Hungary"),
            region = Place(code = "HU-BU", name = "Budapest (capital city)"),
        )

        // When
        val actualLookup = api.use { it.findAirport("BUD") }

        // Then
        assertEquals(AirportLookup.Found(expectedAirport), actualLookup)
    }

    @Test
    fun `when API leaves out optional values then return airport without them`() = runTest {
        // Given
        val body = """
            {"data":{"attributes":{"name":"Field","code":"XX-0001","type":"closed","latitude":1.5,"longitude":2.5}}}
        """.trimIndent()
        val api = AirportsApi(engineAnswering(body), TEST_USER_AGENT)
        val expectedAirport = Airport(
            code = "XX-0001",
            name = "Field",
            type = "closed",
            latitude = 1.5,
            longitude = 2.5,
            elevationFeet = null,
            iataCode = null,
            icaoCode = null,
            gpsCode = null,
            localCode = null,
            country = null,
            region = null,
        )

        // When
        val actualLookup = api.use { it.findAirport("XX-0001") }

        // Then
        assertEquals(AirportLookup.Found(expectedAirport), actualLookup)
    }

    @Test
    fun `when finding airport then request its URL with country and region`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse("airport-lhbp.json"))

        // When
        AirportsApi(engine, TEST_USER_AGENT).use { it.findAirport("BUD") }

        // Then
        val actualRequest = engine.requestHistory.single()
        assertEquals(HttpMethod.Get, actualRequest.method)
        assertEquals("https", actualRequest.url.protocol.name)
        assertEquals("airportsapi.com", actualRequest.url.host)
        assertEquals("/api/airports/BUD", actualRequest.url.encodedPath)
        assertEquals("country,region", actualRequest.url.parameters["include"])
    }

    @Test
    fun `when finding airport then send User-Agent and Accept headers`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse("airport-lhbp.json"))

        // When
        AirportsApi(engine, TEST_USER_AGENT).use { it.findAirport("BUD") }

        // Then
        val actualHeaders = engine.requestHistory.single().headers
        assertEquals(TEST_USER_AGENT, actualHeaders[HttpHeaders.UserAgent])
        assertEquals("application/vnd.api+json", actualHeaders[HttpHeaders.Accept])
    }

    @Test
    fun `when code contains URL characters then keep it in one path segment`() = runTest {
        // Given
        val engine = engineAnswering(body = "", status = HttpStatusCode.NotFound)

        // When
        AirportsApi(engine, TEST_USER_AGENT).use { it.findAirport("../a?b#c") }

        // Then
        assertEquals("/api/airports/..%2Fa%3Fb%23c", engine.requestHistory.single().url.encodedPath)
    }

    @ParameterizedTest(name = "status {0} maps to {1}")
    @ArgumentsSource(ErrorStatusArgumentsProvider::class)
    internal fun `when API answers with an error status then return matching lookup`(
        status: Int,
        expectedLookup: AirportLookup,
    ) = runTest {
        // Given
        val engine = engineAnswering(body = "<html>Error</html>", status = HttpStatusCode.fromValue(status))

        // When
        val actualLookup = AirportsApi(engine, TEST_USER_AGENT).use { it.findAirport("BUD") }

        // Then
        assertEquals(expectedLookup, actualLookup)
    }

    @ParameterizedTest(name = "body ''{0}'' is unavailable")
    @ArgumentsSource(UnreadableBodyArgumentsProvider::class)
    fun `when API answers with an unreadable body then return unavailable`(body: String) = runTest {
        // Given
        val api = AirportsApi(engineAnswering(body), TEST_USER_AGENT)

        // When
        val actualLookup = api.use { it.findAirport("BUD") }

        // Then
        assertEquals(AirportLookup.Unavailable, actualLookup)
    }

    @Test
    fun `when connection fails then return unavailable`() = runTest {
        // Given
        val api = AirportsApi(MockEngine { throw IOException("Connection refused") }, TEST_USER_AGENT)

        // When
        val actualLookup = api.use { it.findAirport("BUD") }

        // Then
        assertEquals(AirportLookup.Unavailable, actualLookup)
    }

    @Test
    fun `when API does not answer in time then return timed out`() = runTest {
        // Given
        val api = AirportsApi(MockEngine { awaitCancellation() }, TEST_USER_AGENT, timeout = 50.milliseconds)

        // When
        val actualLookup = api.use { it.findAirport("BUD") }

        // Then
        assertEquals(AirportLookup.TimedOut, actualLookup)
    }

    @Test
    fun `when caller is cancelled then stop without returning a lookup`() = runTest {
        // Given
        val requestStarted = CompletableDeferred<Unit>()
        val engine = MockEngine {
            requestStarted.complete(Unit)
            awaitCancellation()
        }
        val api = AirportsApi(engine, TEST_USER_AGENT)
        var actualLookup: AirportLookup? = null
        val caller = launch { actualLookup = api.findAirport("BUD") }
        requestStarted.await()

        // When
        caller.cancelAndJoin()

        // Then
        assertNull(actualLookup)
        api.close()
    }

    @Test
    fun `when closed then close the engine too`() {
        // Given
        val engine = engineAnswering(body = "")

        // When
        AirportsApi(engine, TEST_USER_AGENT).close()

        // Then
        assertFalse(engine.isActive)
    }
}

internal class ErrorStatusArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(400, AirportLookup.Unavailable),
        Arguments.of(403, AirportLookup.Unavailable),
        Arguments.of(404, AirportLookup.NotFound),
        Arguments.of(429, AirportLookup.RateLimited),
        Arguments.of(500, AirportLookup.Unavailable),
        Arguments.of(503, AirportLookup.Unavailable),
    )
}

internal class UnreadableBodyArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(""),
        Arguments.of("<html>Welcome</html>"),
        Arguments.of("""{"data":null}"""),
        Arguments.of("""{"data":{"attributes":{"name":"No code"}}}"""),
    )
}
