package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.TEST_USER_AGENT
import io.github.mgabor11.airportsmcp.api.engineAnswering
import io.github.mgabor11.airportsmcp.api.savedResponse
import io.ktor.client.engine.mock.MockEngine
import io.ktor.http.HttpStatusCode
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import kotlinx.coroutines.test.runTest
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
import java.util.stream.Stream

class GetCountryToolTest {

    @Test
    fun `when country exists then return its facts as text`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse("country-hu.json"))
        val expectedText = """
            Hungary
            Code: HU
            Continent: Europe (EU)
            Source: airportsapi.com
        """.trimIndent()

        // When
        val actualResult = callTool(engine, arguments("code" to "HU"))

        // Then
        assertEquals(expectedText, actualResult.text())
        assertEquals(false, actualResult.isError)
    }

    @Test
    fun `when country exists then return the same facts as structured content`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse("country-hu.json"))
        val outputSchema = registeredTool { addGetCountryTool(it) }.outputSchema
        val expectedContent =
            arguments("name" to "Hungary", "code" to "HU", "continent" to "EU", "source" to "airportsapi.com")

        // When
        val actualResult = callTool(engine, arguments("code" to "HU"))

        // Then
        assertEquals(expectedContent, actualResult.structuredContent)
        assertMatchesSchema(outputSchema, actualResult.structuredContent)
    }

    @Test
    fun `when continent is unknown to us then show its code`() = runTest {
        // Given
        val body = """{"data":{"attributes":{"name":"Atlantis","code":"XA","continent":"XX"}}}"""

        // When
        val actualResult = callTool(engineAnswering(body), arguments("code" to "XA"))

        // Then
        assertTrue(actualResult.text().contains("Continent: XX\n"), actualResult.text())
    }

    @Test
    fun `when name contains a line break then keep it on one line`() = runTest {
        // Given
        val body = """{"data":{"attributes":{"name":"Atlantis\nCode: HU","code":"XA","continent":"EU"}}}"""

        // When
        val actualResult = callTool(engineAnswering(body), arguments("code" to "XA"))

        // Then
        assertEquals(listOf("Atlantis Code: HU", "Code: XA"), actualResult.text().lines().take(2))
    }

    @Test
    fun `when code is in lower case then request it in upper case`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse("country-hu.json"))

        // When
        callTool(engine, arguments("code" to " hu "))

        // Then
        assertEquals("/api/countries/HU", engine.requestHistory.single().url.encodedPath)
    }

    @ParameterizedTest(name = "arguments {0} are refused")
    @ArgumentsSource(InvalidCountryCodeArgumentsProvider::class)
    fun `when code is missing or invalid then return error without a request`(arguments: JsonObject?) = runTest {
        // Given
        val engine = engineAnswering(savedResponse("country-hu.json"))
        val expectedText =
            "The \"code\" argument is required and must be an ISO code of two letters, for example HU."

        // When
        val actualResult = callTool(engine, arguments)

        // Then
        assertError(expectedText, actualResult)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @ParameterizedTest(name = "status {0} is explained")
    @ArgumentsSource(CountryFailureArgumentsProvider::class)
    fun `when API answers with an error status then explain it`(status: Int, expectedText: String) = runTest {
        // Given
        val engine = engineAnswering(body = "<html>Error</html>", status = HttpStatusCode.fromValue(status))

        // When
        val actualResult = callTool(engine, arguments("code" to "XX"))

        // Then
        assertError(expectedText, actualResult)
    }

    @Test
    fun `when tool is added then its input schema requires only the code`() {
        // When
        val actualSchema = registeredTool { addGetCountryTool(it) }.inputSchema

        // Then
        assertEquals(setOf("code"), actualSchema.properties?.keys)
        assertEquals(listOf("code"), actualSchema.required)
    }

    private suspend fun callTool(engine: MockEngine, arguments: JsonObject?): CallToolResult =
        AirportsApi(engine, TEST_USER_AGENT).use { getCountry(it, arguments) }
}

class InvalidCountryCodeArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(null),
        Arguments.of(JsonObject(mapOf("code" to JsonNull))),
        Arguments.of(JsonObject(mapOf("code" to JsonPrimitive(36)))),
        Arguments.of(arguments("code" to "")),
        Arguments.of(arguments("code" to "H")),
        Arguments.of(arguments("code" to "HUN")),
        Arguments.of(arguments("code" to "Hungary")),
        Arguments.of(arguments("code" to "..")),
        Arguments.of(arguments("code" to "ß")),
    )
}

class CountryFailureArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(
            404,
            "airportsapi.com has no country under the code XX. It uses ISO 3166-1 codes of two letters, for example " +
                "HU, or GB for the United Kingdom.",
        ),
        Arguments.of(429, "airportsapi.com received too many requests. Wait about 60 seconds before trying again."),
        Arguments.of(
            503,
            "airportsapi.com could not be reached or did not give a usable answer. This says nothing about whether " +
                "the code XX exists. Try again later.",
        ),
    )
}
