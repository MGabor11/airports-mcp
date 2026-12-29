package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.TEST_USER_AGENT
import io.github.mgabor11.airportsmcp.api.engineAnswering
import io.github.mgabor11.airportsmcp.api.engineAnsweringAirports
import io.github.mgabor11.airportsmcp.api.savedResponse
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.concurrent.atomic.AtomicInteger
import java.util.stream.Stream
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class AirportDistanceToolTest {

    @Test
    fun `when both airports exist then return the distance as text`() = runTest {
        // Given
        val expectedText = """
            Budapest Liszt Ferenc International Airport (LHBP) to London Heathrow Airport (EGLL): 1489.5 km (804.3 nautical miles)
            This is the straight-line (great-circle) distance over the earth's surface, not the length of a flight route.
            Source of the coordinates: airportsapi.com
        """.trimIndent()

        // When
        val actualResult = callTool(savedAirports(), arguments("from" to "BUD", "to" to "LHR"))

        // Then
        assertEquals(expectedText, actualResult.text())
        assertEquals(false, actualResult.isError)
    }

    @Test
    fun `when both airports exist then return the same facts as structured content`() = runTest {
        // Given
        val expectedContent = Json.parseToJsonElement(
            """
            {
                "from": {
                    "name": "Budapest Liszt Ferenc International Airport",
                    "code": "LHBP",
                    "iataCode": "BUD"
                },
                "to": {"name": "London Heathrow Airport", "code": "EGLL", "iataCode": "LHR"},
                "distanceKilometres": 1489.5,
                "distanceNauticalMiles": 804.3,
                "note": "This is the straight-line (great-circle) distance over the earth's surface, not the length of a flight route.",
                "source": "airportsapi.com"
            }
            """,
        )

        // When
        val actualResult = callTool(savedAirports(), arguments("from" to "BUD", "to" to "LHR"))

        // Then
        assertEquals(expectedContent, actualResult.structuredContent)
        assertMatchesSchema(registeredTool().outputSchema, actualResult.structuredContent)
    }

    @Test
    fun `when an airport has no IATA code then leave it out`() = runTest {
        // Given
        val engine = engineAnsweringAirports(
            mapOf("BUD" to savedResponse("airport-lhbp.json"), "AU-0001" to savedResponse("airport-au-0001.json")),
        )
        val expectedAirport = Json.parseToJsonElement("""{"name": "Hopetoun Airfield", "code": "AU-0001"}""")

        // When
        val actualResult = callTool(engine, arguments("from" to "BUD", "to" to "AU-0001"))

        // Then
        assertEquals(false, actualResult.isError)
        assertEquals(expectedAirport, actualResult.structuredContent?.get("to"))
    }

    @Test
    fun `when both codes are valid then request both airports at the same time`() = runTest {
        // Given
        val requestCount = AtomicInteger()
        val bothRequested = CompletableDeferred<Unit>()
        // Holds back every answer until both requests are there. One after the other, the first would time out.
        val engine = MockEngine {
            if (requestCount.incrementAndGet() == 2) bothRequested.complete(Unit)
            bothRequested.await()
            respond(savedResponse("airport-lhbp.json"))
        }
        val api = AirportsApi(engine, TEST_USER_AGENT, timeout = 5.seconds)

        // When
        val actualResult = api.use { airportDistance(it, arguments("from" to "BUD", "to" to "LHR")) }

        // Then
        assertEquals(false, actualResult.isError, actualResult.text())
    }

    @ParameterizedTest(name = "{0} to {1} is 0")
    @ArgumentsSource(SameAirportArgumentsProvider::class)
    fun `when both codes are of the same airport then the distance is zero`(from: String, to: String) = runTest {
        // When
        val actualResult = callTool(savedAirports(), arguments("from" to from, "to" to to))

        // Then
        assertEquals(false, actualResult.isError)
        assertEquals(JsonPrimitive(0.0), actualResult.structuredContent?.get("distanceKilometres"))
        assertEquals(JsonPrimitive(0.0), actualResult.structuredContent?.get("distanceNauticalMiles"))
    }

    @ParameterizedTest(name = "arguments {0} are refused because of {1}")
    @ArgumentsSource(InvalidDistanceArgumentsProvider::class)
    fun `when a code is missing or invalid then name it without a request`(
        arguments: JsonObject?,
        expectedNames: List<String>,
    ) = runTest {
        // Given
        val engine = savedAirports()
        val expectedText = expectedNames.joinToString("\n") {
            "The \"$it\" argument is required and must be an airport code of 2 to 10 letters, digits or hyphens, for " +
                "example BUD or LHBP."
        }

        // When
        val actualResult = callTool(engine, arguments)

        // Then
        assertError(expectedText, actualResult)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @ParameterizedTest(name = "{0} to {1}: unknown are {2}")
    @ArgumentsSource(UnknownAirportArgumentsProvider::class)
    fun `when a code is unknown then explain each unknown code once`(
        from: String,
        to: String,
        expectedCodes: List<String>,
    ) = runTest {
        // Given
        val expectedText = expectedCodes.joinToString("\n") { notFoundText(it) }

        // When
        val actualResult = callTool(savedAirports(), arguments("from" to from, "to" to to))

        // Then
        assertError(expectedText, actualResult)
    }

    @Test
    fun `when an airport has no coordinates then say which one`() = runTest {
        // Given
        val engine = engineAnsweringAirports(
            mapOf("BUD" to savedResponse("airport-lhbp.json"), "XX-1" to airportWithoutCoordinates),
        )

        // When
        val actualResult = callTool(engine, arguments("from" to "BUD", "to" to "xx-1"))

        // Then
        assertError(noCoordinatesText("XX-1"), actualResult)
    }

    @Test
    fun `when both airports have a different problem then explain both`() = runTest {
        // Given
        val engine = engineAnsweringAirports(mapOf("XX-1" to airportWithoutCoordinates))

        // When
        val actualResult = callTool(engine, arguments("from" to "XX-1", "to" to "ZZZZ"))

        // Then
        assertError("${noCoordinatesText("XX-1")}\n${notFoundText("ZZZZ")}", actualResult)
    }

    @Test
    fun `when API receives too many requests then explain it once`() = runTest {
        // Given
        val engine = engineAnswering(body = "", status = HttpStatusCode.TooManyRequests)

        // When
        val actualResult = callTool(engine, arguments("from" to "BUD", "to" to "LHR"))

        // Then
        assertError(
            "airportsapi.com received too many requests. Wait about 60 seconds before trying again.",
            actualResult,
        )
    }

    @Test
    fun `when API says how long to wait then explain it once`() = runTest {
        // Given
        val engine = MockEngine {
            respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "37"))
        }

        // When
        val actualResult = callTool(engine, arguments("from" to "BUD", "to" to "LHR"))

        // Then
        assertError(
            "airportsapi.com received too many requests. Wait about 40 seconds before trying again.",
            actualResult,
        )
    }

    @Test
    fun `when API is unavailable then say that it proves nothing about the codes`() = runTest {
        // Given
        val engine = engineAnswering(body = "", status = HttpStatusCode.ServiceUnavailable)
        val expectedText = listOf("BUD", "LHR").joinToString("\n") {
            "airportsapi.com could not be reached or did not give a usable answer. This says nothing about whether " +
                "the code $it exists. Try again later."
        }

        // When
        val actualResult = callTool(engine, arguments("from" to "BUD", "to" to "LHR"))

        // Then
        assertError(expectedText, actualResult)
    }

    @Test
    fun `when API does not answer in time then explain it once`() = runTest {
        // Given
        val api = AirportsApi(MockEngine { awaitCancellation() }, TEST_USER_AGENT, timeout = 50.milliseconds)

        // When
        val actualResult = api.use { airportDistance(it, arguments("from" to "BUD", "to" to "LHR")) }

        // Then
        assertError("airportsapi.com took too long to answer. Try again later.", actualResult)
    }

    @Test
    fun `when tool is added then its input schema requires both codes`() {
        // When
        val actualTool = registeredTool()

        // Then
        assertEquals("airport_distance", actualTool.name)
        assertEquals(listOf("from", "to"), actualTool.inputSchema.required)
        assertEquals(setOf("from", "to"), actualTool.inputSchema.properties?.keys)
    }

    private suspend fun callTool(engine: MockEngine, arguments: JsonObject?): CallToolResult =
        AirportsApi(engine, TEST_USER_AGENT).use { airportDistance(it, arguments) }

    private fun registeredTool(): Tool = registeredTool { addAirportDistanceTool(it) }
}

private val airportWithoutCoordinates = """
    {"data":{"attributes":{"name":"Field","code":"XX-1","type":"closed","latitude":null,"longitude":null}}}
""".trimIndent()

private fun savedAirports(): MockEngine {
    val budapest = savedResponse("airport-lhbp.json")
    return engineAnsweringAirports(
        mapOf("BUD" to budapest, "LHBP" to budapest, "LHR" to savedResponse("airport-egll.json")),
    )
}

private fun notFoundText(code: String) =
    "airportsapi.com has no airport under the code $code. It finds airports by IATA code or by its own main code, " +
        "which is usually the ICAO code, so the airport may still exist under another code. City codes such as LON " +
        "do not work."

private fun noCoordinatesText(code: String) =
    "airportsapi.com has no coordinates for the airport $code, so the distance can't be calculated."

class SameAirportArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("BUD", "BUD"),
        Arguments.of("BUD", " bud "),
        Arguments.of("BUD", "LHBP"),
    )
}

class InvalidDistanceArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(null, listOf("from", "to")),
        Arguments.of(arguments("from" to "B", "to" to "../countries"), listOf("from", "to")),
        Arguments.of(arguments("from" to "BUD"), listOf("to")),
        Arguments.of(arguments("to" to "LHR"), listOf("from")),
        Arguments.of(arguments("from" to "BUD") + ("to" to JsonNull), listOf("to")),
        Arguments.of(arguments("to" to "LHR") + ("from" to JsonPrimitive(1234)), listOf("from")),
    )
}

class UnknownAirportArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("ZZZZ", "LHR", listOf("ZZZZ")),
        Arguments.of("BUD", "zzzz", listOf("ZZZZ")),
        Arguments.of("YYYY", "ZZZZ", listOf("YYYY", "ZZZZ")),
        Arguments.of("ZZZZ", "ZZZZ", listOf("ZZZZ")),
    )
}
