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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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

private const val REGIONS = "regions-hu.json"
private const val NEXT_CURSOR = "eyJyZWdpb25zLmlkIjoxMjk4LCJfcG9pbnRzVG9OZXh0SXRlbXMiOnRydWV9"

class ListRegionsToolTest {

    @Test
    fun `when there are more regions then list this page and give the cursor`() = runTest {
        // Given
        val expectedText = """
            2 regions on this page, and there are more:
            Baranya County | HU-BA | Hungary (HU)
            Békéscsaba (city) | HU-BC | Hungary (HU)
            For the next page, repeat the call with the same filters and this cursor: $NEXT_CURSOR
            Source: airportsapi.com
        """.trimIndent()

        // When
        val actualResult = callTool(engineAnswering(savedResponse(REGIONS)), arguments("country" to "HU"))

        // Then
        assertEquals(expectedText, actualResult.text())
        assertEquals(false, actualResult.isError)
    }

    @Test
    fun `when regions are found then return the same facts as structured content`() = runTest {
        // Given
        val outputSchema = registeredTool { addListRegionsTool(it) }.outputSchema
        val expectedContent = Json.parseToJsonElement(
            """
            {
                "regions": [
                    {"name": "Baranya County", "code": "HU-BA", "country": {"code": "HU", "name": "Hungary"}},
                    {"name": "Békéscsaba (city)", "code": "HU-BC", "country": {"code": "HU", "name": "Hungary"}}
                ],
                "nextCursor": "$NEXT_CURSOR",
                "source": "airportsapi.com"
            }
            """,
        )

        // When
        val actualResult = callTool(engineAnswering(savedResponse(REGIONS)), arguments("country" to "HU"))

        // Then
        assertEquals(expectedContent, actualResult.structuredContent)
        assertPageMatchesSchema(outputSchema, actualResult.structuredContent, listName = "regions")
    }

    @Test
    fun `when all arguments are given then send them`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse(REGIONS))
        val arguments = arguments("country" to "hu", "name" to "pest", "cursor" to NEXT_CURSOR) +
            ("limit" to JsonPrimitive(100))

        // When
        callTool(engine, arguments)

        // Then
        val actualUrl = engine.requestHistory.single().url
        assertEquals("/api/countries/HU/regions", actualUrl.encodedPath)
        assertEquals("pest", actualUrl.parameters["filter[name]"])
        assertEquals("100", actualUrl.parameters["page[size]"])
        assertEquals(NEXT_CURSOR, actualUrl.parameters["page[cursor]"])
    }

    @Test
    fun `when only a name is given then search the regions of all countries`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse(REGIONS))

        // When
        callTool(engine, arguments("name" to "Bavaria"))

        // Then
        val actualUrl = engine.requestHistory.single().url
        assertEquals("/api/regions", actualUrl.encodedPath)
        assertEquals("Bavaria", actualUrl.parameters["filter[name]"])
        assertEquals("30", actualUrl.parameters["page[size]"])
    }

    @ParameterizedTest(name = "no match for {0}")
    @ArgumentsSource(NoRegionArgumentsProvider::class)
    fun `when no region matches then return an empty list with a hint`(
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
        assertEquals(JsonArray(emptyList()), actualResult.structuredContent?.get("regions"))
        assertNull(actualResult.structuredContent?.get("nextCursor"))
    }

    @ParameterizedTest(name = "arguments {0} are refused")
    @ArgumentsSource(InvalidRegionFilterArgumentsProvider::class)
    fun `when arguments are invalid then explain it without a request`(
        arguments: JsonObject?,
        expectedText: String,
    ) = runTest {
        // Given
        val engine = engineAnswering(savedResponse(REGIONS))

        // When
        val actualResult = callTool(engine, arguments)

        // Then
        assertError(expectedText, actualResult)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @ParameterizedTest(name = "status {0} for {1} is explained")
    @ArgumentsSource(RegionListFailureArgumentsProvider::class)
    fun `when API answers with an error status then explain it`(
        status: Int,
        arguments: JsonObject,
        expectedText: String,
    ) = runTest {
        // Given
        val engine = engineAnswering(body = "<html>Error</html>", status = HttpStatusCode.fromValue(status))

        // When
        val actualResult = callTool(engine, arguments)

        // Then
        assertError(expectedText, actualResult)
    }

    @Test
    fun `when tool is added then its input schema offers every argument and requires none`() {
        // When
        val actualSchema = registeredTool { addListRegionsTool(it) }.inputSchema

        // Then
        val actualProperties = checkNotNull(actualSchema.properties)
        assertEquals(setOf("country", "name", "limit", "cursor"), actualProperties.keys)
        assertLength(2..100, actualProperties.getValue("name"))
        assertTrue(actualSchema.required.isNullOrEmpty())
    }

    private suspend fun callTool(engine: MockEngine, arguments: JsonObject?): CallToolResult =
        AirportsApi(engine, TEST_USER_AGENT).use { listRegions(it, arguments) }
}

class NoRegionArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(arguments("country" to "AQ"), "No region matches all of these filters."),
        Arguments.of(
            arguments("name" to "Bayern"),
            "No region matches all of these filters. Each region has only one name here, usually in English: " +
                "Bavaria, not Bayern.",
        ),
        Arguments.of(
            arguments("name" to "Anse étoile"),
            "No region matches all of these filters. Each region has only one name here, usually in English: " +
                "Bavaria, not Bayern. airportsapi.com can't find a capital letter with an accent, so search for the " +
                "part after it: rebro for Örebro.",
        ),
    )
}

class InvalidRegionFilterArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(null, "At least one of these arguments is required: country, name."),
        Arguments.of(
            JsonObject(mapOf("country" to JsonNull, "limit" to JsonPrimitive(5))),
            "At least one of these arguments is required: country, name.",
        ),
        Arguments.of(
            arguments("country" to "Hungary"),
            """The "country" argument must be an ISO code of two letters, for example HU.""",
        ),
        Arguments.of(
            arguments("country" to "HU", "cursor" to "a b"),
            """The "cursor" argument must be the nextCursor of the previous page, unchanged.""",
        ),
    )
}

class RegionListFailureArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(
            404,
            arguments("country" to "XX"),
            "airportsapi.com has no country under the code XX. It uses ISO 3166-1 codes of two letters, for example " +
                "HU, or GB for the United Kingdom.",
        ),
        Arguments.of(
            404,
            arguments("name" to "Bavaria"),
            "airportsapi.com did not find its list of regions. This does not mean that there are no such regions.",
        ),
        Arguments.of(
            500,
            arguments("country" to "HU"),
            "airportsapi.com could not be reached or did not give a usable answer. This does not mean that there " +
                "are no such regions. Try again later.",
        ),
    )
}
