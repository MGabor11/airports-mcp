package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.TEST_USER_AGENT
import io.github.mgabor11.airportsmcp.api.engineAnswering
import io.github.mgabor11.airportsmcp.api.savedResponse
import io.ktor.client.engine.mock.MockEngine
import io.ktor.http.HttpStatusCode
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

private const val COUNTRIES = "countries-united.json"
private const val NEXT_CURSOR = "eyJjb3VudHJpZXMuaWQiOjc4LCJfcG9pbnRzVG9OZXh0SXRlbXMiOnRydWV9"

class ListCountriesToolTest {

    @Test
    fun `when there are more countries then list this page and give the cursor`() = runTest {
        // Given
        val cursor = savedCursor()
        val expectedText = """
            2 countries on this page, and there are more:
            United Arab Emirates | AE | Asia (AS)
            United Kingdom | GB | Europe (EU)
            For the next page, repeat the call with the same filters and this cursor: $cursor
            Source: airportsapi.com
        """.trimIndent()

        // When
        val actualResult = callTool(engineAnswering(savedResponse(COUNTRIES)), arguments("name" to "united"))

        // Then
        assertEquals(expectedText, actualResult.text())
        assertEquals(false, actualResult.isError)
    }

    @Test
    fun `when countries are found then return the same facts as structured content`() = runTest {
        // Given
        val outputSchema = registeredTool { addListCountriesTool(it) }.outputSchema
        val expectedContent = Json.parseToJsonElement(
            """
            {
                "countries": [
                    {"name": "United Arab Emirates", "code": "AE", "continent": "AS"},
                    {"name": "United Kingdom", "code": "GB", "continent": "EU"}
                ],
                "nextCursor": "${savedCursor()}",
                "source": "airportsapi.com"
            }
            """,
        )

        // When
        val actualResult = callTool(engineAnswering(savedResponse(COUNTRIES)), arguments("name" to "united"))

        // Then
        assertEquals(expectedContent, actualResult.structuredContent)
        assertPageMatchesSchema(outputSchema, actualResult.structuredContent, listName = "countries")
    }

    @Test
    fun `when no argument is given then request the first page of all countries`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse(COUNTRIES))

        // When
        val actualResult = callTool(engine, arguments = null)

        // Then
        val actualUrl = engine.requestHistory.single().url
        assertEquals(false, actualResult.isError)
        assertEquals("/api/countries", actualUrl.encodedPath)
        assertEquals(setOf("page[size]"), actualUrl.parameters.names())
        assertEquals("30", actualUrl.parameters["page[size]"])
    }

    @Test
    fun `when all arguments are given then send them`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse(COUNTRIES))
        val arguments = arguments("name" to "united", "continent" to "EU", "cursor" to NEXT_CURSOR) +
            ("limit" to JsonPrimitive(100))

        // When
        callTool(engine, arguments)

        // Then
        val actualParameters = engine.requestHistory.single().url.parameters
        assertEquals("united", actualParameters["filter[name]"])
        assertEquals("EU", actualParameters["filter[continent]"])
        assertEquals("100", actualParameters["page[size]"])
        assertEquals(NEXT_CURSOR, actualParameters["page[cursor]"])
    }

    @ParameterizedTest(name = "no match for {0}")
    @ArgumentsSource(NoCountryArgumentsProvider::class)
    fun `when no country matches then return an empty list with a hint`(
        arguments: JsonObject,
        expectedHint: String,
    ) = runTest {
        // Given
        val body = """{"data":[],"links":[],"meta":{"next_cursor":null,"prev_cursor":null}}"""

        // When
        val actualResult = callTool(engineAnswering(body), arguments)

        // Then
        assertEquals("$expectedHint\nSource: airportsapi.com", actualResult.text())
        assertEquals(false, actualResult.isError)
        assertEquals(JsonArray(emptyList()), actualResult.structuredContent?.get("countries"))
        assertNull(actualResult.structuredContent?.get("nextCursor"))
    }

    @ParameterizedTest(name = "arguments {0} are refused")
    @ArgumentsSource(InvalidCountryFilterArgumentsProvider::class)
    fun `when arguments are invalid then explain it without a request`(
        arguments: JsonObject,
        expectedText: String,
    ) = runTest {
        // Given
        val engine = engineAnswering(savedResponse(COUNTRIES))

        // When
        val actualResult = callTool(engine, arguments)

        // Then
        assertError(expectedText, actualResult)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @ParameterizedTest(name = "status {0} is explained")
    @ArgumentsSource(CountryListFailureArgumentsProvider::class)
    fun `when API answers with an error status then explain it`(status: Int, expectedText: String) = runTest {
        // Given
        val engine = engineAnswering(body = "<html>Error</html>", status = HttpStatusCode.fromValue(status))

        // When
        val actualResult = callTool(engine, arguments = null)

        // Then
        assertError(expectedText, actualResult)
    }

    @Test
    fun `when tool is added then its input schema offers every argument and requires none`() {
        // Given
        val expectedContinents = listOf("AF", "AN", "AS", "EU", "NA", "OC", "SA").map { JsonPrimitive(it) }

        // When
        val actualSchema = registeredTool { addListCountriesTool(it) }.inputSchema

        // Then
        val actualProperties = checkNotNull(actualSchema.properties)
        assertEquals(setOf("name", "continent", "limit", "cursor"), actualProperties.keys)
        assertLength(2..100, actualProperties.getValue("name"))
        assertEquals(JsonArray(expectedContinents), actualProperties.getValue("continent").jsonObject["enum"])
        assertTrue(actualSchema.required.isNullOrEmpty())
    }

    /** Read from the saved answer, because the cursor means nothing to this server. */
    private fun savedCursor(): String {
        val meta = Json.parseToJsonElement(savedResponse(COUNTRIES)).jsonObject.getValue("meta").jsonObject
        return (meta.getValue("next_cursor") as JsonPrimitive).content
    }

    private suspend fun callTool(engine: MockEngine, arguments: JsonObject?): CallToolResult =
        AirportsApi(engine, TEST_USER_AGENT).use { listCountries(it, arguments) }
}

class NoCountryArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(arguments("continent" to "AN"), "No country matches all of these filters."),
        Arguments.of(
            arguments("name" to "Holland"),
            "No country matches all of these filters. Each country has only one name here, in English: Turkey, not " +
                "Türkiye.",
        ),
        Arguments.of(
            arguments("name" to "Åland"),
            "No country matches all of these filters. Each country has only one name here, in English: Turkey, not " +
                "Türkiye. airportsapi.com can't find a capital letter with an accent, so search for the part after " +
                "it: rebro for Örebro.",
        ),
    )
}

class InvalidCountryFilterArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(
            arguments("continent" to "Europe"),
            """The "continent" argument must be one of AF, AN, AS, EU, NA, OC, SA.""",
        ),
        Arguments.of(
            arguments("name" to "Chad, Mali"),
            """The "name" argument must be 2 to 100 characters without a comma, because airportsapi.com reads a """ +
                """comma as "or".""",
        ),
        Arguments.of(
            JsonObject(mapOf("limit" to JsonPrimitive(101))),
            """The "limit" argument must be a whole number from 1 to 100.""",
        ),
    )
}

class CountryListFailureArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(
            404,
            "airportsapi.com did not find its list of countries. This does not mean that there are no such countries.",
        ),
        Arguments.of(
            500,
            "airportsapi.com could not be reached or did not give a usable answer. This does not mean that there " +
                "are no such countries. Try again later.",
        ),
    )
}
