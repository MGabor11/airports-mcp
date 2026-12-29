package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.TEST_USER_AGENT
import io.github.mgabor11.airportsmcp.api.engineAnswering
import io.github.mgabor11.airportsmcp.api.savedResponse
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream
import kotlin.time.Duration.Companion.milliseconds

class GetAirportToolTest {

    @Test
    fun `when airport exists then return its facts as text`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse("airport-lhbp.json"))
        val expectedText = """
            Budapest Liszt Ferenc International Airport
            Codes: main LHBP, IATA BUD, ICAO LHBP, GPS LHBP
            Type: large airport
            Coordinates: 47.43018, 19.262393
            Elevation: 495 ft
            Country: Hungary (HU)
            Region: Budapest (capital city) (HU-BU)
            Source: airportsapi.com
        """.trimIndent()

        // When
        val actualResult = callTool(engine, codeArgument("BUD"))

        // Then
        assertEquals(listOf(TextContent(expectedText)), actualResult.content)
        assertEquals(false, actualResult.isError)
    }

    @Test
    fun `when airport exists then return the same facts as structured content`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse("airport-lhbp.json"))
        val expectedContent = Json.parseToJsonElement(
            """
            {
                "name": "Budapest Liszt Ferenc International Airport",
                "code": "LHBP",
                "iataCode": "BUD",
                "icaoCode": "LHBP",
                "gpsCode": "LHBP",
                "type": "large_airport",
                "latitude": 47.43018,
                "longitude": 19.262393,
                "elevationFeet": 495,
                "country": {"code": "HU", "name": "Hungary"},
                "region": {"code": "HU-BU", "name": "Budapest (capital city)"},
                "source": "airportsapi.com"
            }
            """,
        )

        // When
        val actualResult = callTool(engine, codeArgument("BUD"))

        // Then
        assertEquals(expectedContent, actualResult.structuredContent)
    }

    @Test
    fun `when airport is closed and has few facts then say so and leave out the rest`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse("airport-au-0001.json"))
        val expectedText = """
            Hopetoun Airfield
            Codes: main AU-0001
            Type: closed, no longer in use
            Coordinates: -33.90850067138672, 120.14700317382812
            Country: Australia (AU)
            Region: Western Australia (AU-WA)
            Source: airportsapi.com
        """.trimIndent()
        val expectedKeys = setOf("name", "code", "type", "latitude", "longitude", "country", "region", "source")

        // When
        val actualResult = callTool(engine, codeArgument("AU-0001"))

        // Then
        assertEquals(listOf(TextContent(expectedText)), actualResult.content)
        assertEquals(expectedKeys, actualResult.structuredContent?.keys)
    }

    @Test
    fun `when coordinate is close to zero then write it without an exponent`() = runTest {
        // Given
        val body = """
            {"data":{"attributes":{"name":"Field","code":"XX","type":"heliport","latitude":0.0001,"longitude":-0.5}}}
        """.trimIndent()

        // When
        val actualResult = callTool(engineAnswering(body), codeArgument("XX"))

        // Then
        assertTrue(actualResult.text().contains("Coordinates: 0.00010, -0.5"), actualResult.text())
    }

    @Test
    fun `when airport has no coordinates then leave them out`() = runTest {
        // Given
        val body = """
            {"data":{"attributes":{"name":"Field","code":"XX-1","type":"heliport","latitude":null,"longitude":null}}}
        """.trimIndent()
        val expectedText = """
            Field
            Codes: main XX-1
            Type: heliport
            Source: airportsapi.com
        """.trimIndent()

        // When
        val actualResult = callTool(engineAnswering(body), codeArgument("XX-1"))

        // Then
        assertEquals(expectedText, actualResult.text())
        assertMatchesSchema(registeredTool().outputSchema, actualResult.structuredContent)
    }

    @ParameterizedTest(name = "code ''{0}'' is requested as {1}")
    @ArgumentsSource(ValidCodeArgumentsProvider::class)
    fun `when code is valid then request it in upper case`(code: String, expectedCode: String) = runTest {
        // Given
        val engine = engineAnswering(savedResponse("airport-lhbp.json"))

        // When
        callTool(engine, codeArgument(code))

        // Then
        assertEquals("/api/airports/$expectedCode", engine.requestHistory.single().url.encodedPath)
    }

    @ParameterizedTest(name = "arguments {0} are refused")
    @ArgumentsSource(InvalidArgumentsProvider::class)
    fun `when code is missing or invalid then return error without a request`(arguments: JsonObject?) = runTest {
        // Given
        val engine = engineAnswering(savedResponse("airport-lhbp.json"))
        val expectedText = "The \"code\" argument is required and must be an airport code of 2 to 10 letters, digits " +
            "or hyphens, for example BUD or LHBP."

        // When
        val actualResult = callTool(engine, arguments)

        // Then
        assertError(expectedText, actualResult)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @ParameterizedTest(name = "status {0} is explained")
    @ArgumentsSource(ErrorMessageArgumentsProvider::class)
    fun `when API answers with an error status then explain it`(status: Int, expectedText: String) = runTest {
        // Given
        val engine = engineAnswering(body = "<html>Error</html>", status = HttpStatusCode.fromValue(status))

        // When
        val actualResult = callTool(engine, codeArgument("zzzz"))

        // Then
        assertError(expectedText, actualResult)
    }

    @ParameterizedTest(name = "Retry-After {0}: wait about {1} seconds")
    @CsvSource("11, 20", "40, 40", "3600, 60")
    fun `when API says how long to wait then pass it on in round numbers`(
        retryAfter: String,
        expectedSeconds: Int,
    ) = runTest {
        // Given
        val engine = MockEngine {
            respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, retryAfter))
        }

        // When
        val actualResult = callTool(engine, codeArgument("BUD"))

        // Then
        assertError(
            "airportsapi.com received too many requests. Wait about $expectedSeconds seconds before trying again.",
            actualResult,
        )
    }

    @Test
    fun `when API does not answer in time then explain it`() = runTest {
        // Given
        val api = AirportsApi(MockEngine { awaitCancellation() }, TEST_USER_AGENT, timeout = 50.milliseconds)

        // When
        val actualResult = api.use { getAirport(it, codeArgument("BUD")) }

        // Then
        assertError("airportsapi.com took too long to answer. Try again later.", actualResult)
    }

    @Test
    fun `when tool is added then server offers get_airport with a title and description`() {
        // When
        val actualTool = registeredTool()

        // Then
        assertEquals("get_airport", actualTool.name)
        assertEquals("Get airport", actualTool.title)
        assertFalse(actualTool.description.isNullOrBlank())
    }

    @Test
    fun `when tool is added then its input schema requires code as a string`() {
        // When
        val actualSchema = registeredTool().inputSchema

        // Then
        assertEquals(listOf("code"), actualSchema.required)
        assertEquals(setOf("code"), actualSchema.properties?.keys)
        assertEquals(JsonPrimitive("string"), actualSchema.properties?.get("code")?.jsonObject?.get("type"))
    }

    @Test
    fun `when tool is added then it is marked as read-only and open-world`() {
        // Given
        val expectedAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true)

        // When
        val actualTool = registeredTool()

        // Then
        assertEquals(expectedAnnotations, actualTool.annotations)
    }

    @ParameterizedTest(name = "{0} matches the output schema")
    @ArgumentsSource(SavedAirportArgumentsProvider::class)
    fun `when airport exists then structured content matches the output schema`(fileName: String) = runTest {
        // Given
        val outputSchema = checkNotNull(registeredTool().outputSchema)

        // When
        val actualResult = callTool(engineAnswering(savedResponse(fileName)), codeArgument("BUD"))

        // Then
        val actualKeys = checkNotNull(actualResult.structuredContent).keys
        assertTrue(actualKeys.containsAll(outputSchema.required.orEmpty()), "a required field is missing")
        assertTrue(outputSchema.properties.orEmpty().keys.containsAll(actualKeys), "a field is not in the schema")
    }

    private suspend fun callTool(engine: MockEngine, arguments: JsonObject?): CallToolResult =
        AirportsApi(engine, TEST_USER_AGENT).use { getAirport(it, arguments) }

    private fun registeredTool(): Tool = registeredTool { addGetAirportTool(it) }
}

private fun codeArgument(code: String) = JsonObject(mapOf("code" to JsonPrimitive(code)))

class ValidCodeArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("BUD", "BUD"),
        Arguments.of("bud", "BUD"),
        Arguments.of("  LHBP ", "LHBP"),
        Arguments.of("hu-0001", "HU-0001"),
        Arguments.of("AB", "AB"),
        Arguments.of("ABCDEFGHIJ", "ABCDEFGHIJ"),
    )
}

class InvalidArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(null),
        Arguments.of(JsonObject(emptyMap())),
        Arguments.of(JsonObject(mapOf("code" to JsonNull))),
        Arguments.of(JsonObject(mapOf("code" to JsonPrimitive(1234)))),
        Arguments.of(JsonObject(mapOf("code" to JsonArray(listOf(JsonPrimitive("BUD")))))),
        Arguments.of(codeArgument("")),
        Arguments.of(codeArgument("   ")),
        Arguments.of(codeArgument("B")),
        Arguments.of(codeArgument("ABCDEFGHIJK")),
        Arguments.of(codeArgument("../countries")),
        Arguments.of(codeArgument("BUD?a=b")),
        Arguments.of(codeArgument("B/D")),
        Arguments.of(codeArgument("B D")),
        Arguments.of(codeArgument("BUD\nLHR")),
        Arguments.of(codeArgument("ßß")),
    )
}

class ErrorMessageArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(
            404,
            "airportsapi.com has no airport under the code ZZZZ. It finds airports by IATA code or by its own main " +
                "code, which is usually the ICAO code, so the airport may still exist under another code. City codes " +
                "such as LON do not work.",
        ),
        Arguments.of(
            429,
            "airportsapi.com received too many requests. Wait about 60 seconds before trying again.",
        ),
        Arguments.of(
            503,
            "airportsapi.com could not be reached or did not give a usable answer. This says nothing about whether " +
                "the code ZZZZ exists. Try again later.",
        ),
    )
}

class SavedAirportArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("airport-lhbp.json"),
        Arguments.of("airport-au-0001.json"),
    )
}
