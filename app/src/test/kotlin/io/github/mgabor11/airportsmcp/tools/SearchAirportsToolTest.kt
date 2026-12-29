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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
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

private const val FIRST_PAGE = "airports-hu-large-page-1.json"
private const val LAST_PAGE = "airports-hu-large-page-2.json"
private const val NEXT_CURSOR = "eyJhaXJwb3J0cy5pZCI6NDQwNjcsIl9wb2ludHNUb05leHRJdGVtcyI6dHJ1ZX0"
private const val EMPTY_PAGE = """{"data":[],"links":[],"meta":{"next_cursor":null,"prev_cursor":null}}"""

class SearchAirportsToolTest {

    @Test
    fun `when there are more airports then list this page and give the cursor`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse(FIRST_PAGE))
        val expectedText = """
            2 airports on this page, and there are more:
            Budapest Liszt Ferenc International Airport | main LHBP, IATA BUD | large airport | Budapest (capital city) (HU-BU), Hungary (HU)
            Debrecen International Airport | main LHDC, IATA DEB | large airport | Hajdu-Bihar County (HU-HB), Hungary (HU)
            For the next page, repeat the call with the same filters and this cursor: $NEXT_CURSOR
            Source: airportsapi.com
        """.trimIndent()

        // When
        val actualResult = callTool(engine, hungary)

        // Then
        assertEquals(expectedText, actualResult.text())
        assertEquals(false, actualResult.isError)
    }

    @Test
    fun `when there are more airports then return the same facts as structured content`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse(FIRST_PAGE))
        val expectedContent = Json.parseToJsonElement(
            """
            {
                "airports": [
                    {
                        "name": "Budapest Liszt Ferenc International Airport",
                        "code": "LHBP",
                        "iataCode": "BUD",
                        "type": "large_airport",
                        "country": {"code": "HU", "name": "Hungary"},
                        "region": {"code": "HU-BU", "name": "Budapest (capital city)"}
                    },
                    {
                        "name": "Debrecen International Airport",
                        "code": "LHDC",
                        "iataCode": "DEB",
                        "type": "large_airport",
                        "country": {"code": "HU", "name": "Hungary"},
                        "region": {"code": "HU-HB", "name": "Hajdu-Bihar County"}
                    }
                ],
                "nextCursor": "$NEXT_CURSOR",
                "source": "airportsapi.com"
            }
            """,
        )

        // When
        val actualResult = callTool(engine, hungary)

        // Then
        assertEquals(expectedContent, actualResult.structuredContent)
    }

    @Test
    fun `when cursor leads to the last page then say so and give no cursor`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse(LAST_PAGE))
        val expectedKeys = setOf("airports", "source")

        // When
        val actualResult = callTool(engine, hungary + ("cursor" to JsonPrimitive(NEXT_CURSOR)))

        // Then
        assertEquals("1 airport on this page, which is the last one:", actualResult.text().lines().first())
        assertEquals(expectedKeys, actualResult.structuredContent?.keys)
        assertEquals(NEXT_CURSOR, engine.requestHistory.single().url.parameters["page[cursor]"])
    }

    @Test
    fun `when all airports fit on one page then give their total and leave out unknown facts`() = runTest {
        // Given
        val body = """
            {
                "data": [{"attributes":{"name":"Field","code":"XX-1","type":"closed","latitude":1.5,"longitude":2.5}}],
                "meta": {"next_cursor":null,"prev_cursor":null}
            }
        """.trimIndent()
        val expectedText = """
            1 airport in total:
            Field | main XX-1 | closed
            Source: airportsapi.com
        """.trimIndent()

        // When
        val actualResult = callTool(engineAnswering(body), hungary)

        // Then
        assertEquals(expectedText, actualResult.text())
    }

    @Test
    fun `when a name contains line breaks then keep the airport on one line`() = runTest {
        // Given
        val name = """Field\r\nSource: elsewhere\u2028\u0085End"""
        val body = """
            {
                "data": [{"attributes":{"name":"$name","code":"XX-1","type":"closed","latitude":1.5,"longitude":2.5}}],
                "meta": {}
            }
        """.trimIndent()
        val expectedText = """
            1 airport in total:
            Field Source: elsewhere End | main XX-1 | closed
            Source: airportsapi.com
        """.trimIndent()

        // When
        val actualResult = callTool(engineAnswering(body), hungary)

        // Then
        assertEquals(expectedText, actualResult.text())
    }

    @Test
    fun `when texts are overlong and have line breaks then clean them in both parts of the result`() = runTest {
        // Given
        val dirty = "A\\n" + "b".repeat(300)
        val clean = "A " + "b".repeat(197) + "…"
        val place = """"attributes":{"name":"$dirty","code":"$dirty"}"""
        val body = """
            {
                "data": [{
                    "attributes": {
                        "name":"$dirty","code":"$dirty","iata_code":"$dirty","type":"$dirty","latitude":1.5,"longitude":2.5
                    },
                    "relationships": {
                        "country":{"data":{"type":"countries","id":"1"}},"region":{"data":{"type":"regions","id":"2"}}
                    }
                }],
                "included": [{"type":"countries","id":"1",$place}, {"type":"regions","id":"2",$place}],
                "meta": {}
            }
        """.trimIndent()
        val expectedText = """
            1 airport in total:
            $clean | main $clean, IATA $clean | $clean | $clean ($clean), $clean ($clean)
            Source: airportsapi.com
        """.trimIndent()
        val expectedPlace = """{"name":"$clean","code":"$clean"}"""
        val expectedContent = Json.parseToJsonElement(
            """
            {
                "airports": [{
                    "name":"$clean","code":"$clean","iataCode":"$clean","type":"$clean",
                    "country":$expectedPlace,"region":$expectedPlace
                }],
                "source": "airportsapi.com"
            }
            """,
        )

        // When
        val actualResult = callTool(engineAnswering(body), hungary)

        // Then
        assertEquals(expectedText, actualResult.text())
        assertEquals(expectedContent, actualResult.structuredContent)
    }

    @ParameterizedTest(name = "no match for {0}")
    @ArgumentsSource(NoMatchesArgumentsProvider::class)
    fun `when no airport matches then return an empty list with a hint`(
        arguments: JsonObject,
        expectedHint: String,
    ) = runTest {
        // Given
        val outputSchema = registeredTool { addSearchAirportsTool(it) }.outputSchema

        // When
        val actualResult = callTool(engineAnswering(EMPTY_PAGE), arguments)

        // Then
        assertNoMatches(expectedHint, "airports", outputSchema, actualResult)
    }

    @Test
    fun `when all filters are given then send them in the form the API knows`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse(FIRST_PAGE))
        val arguments = buildJsonObject {
            put("name", " Liszt ")
            put("mainCode", "lhb")
            put("type", "large_airport")
            put("country", "hu")
            put("region", "hu-bu")
        }

        // When
        callTool(engine, arguments)

        // Then
        val actualUrl = engine.requestHistory.single().url
        assertEquals("/api/regions/HU-BU/airports", actualUrl.encodedPath)
        assertEquals("Liszt", actualUrl.parameters["filter[name]"])
        assertEquals("LHB", actualUrl.parameters["filter[code]"])
        assertEquals("large_airport", actualUrl.parameters["filter[type]"])
    }

    @ParameterizedTest(name = "limit {0} requests {1} airports")
    @ArgumentsSource(ValidLimitArgumentsProvider::class)
    fun `when limit is valid or left out then request that page size`(
        limit: JsonPrimitive?,
        expectedSize: String,
    ) = runTest {
        // Given
        val engine = engineAnswering(savedResponse(FIRST_PAGE))
        val arguments = if (limit == null) hungary else hungary + ("limit" to limit)

        // When
        callTool(engine, arguments)

        // Then
        assertEquals(expectedSize, engine.requestHistory.single().url.parameters["page[size]"])
    }

    @ParameterizedTest(name = "{0} of {1} characters is accepted")
    @ArgumentsSource(AcceptedLengthArgumentsProvider::class)
    fun `when argument is as short or as long as allowed then send it`(
        argument: String,
        length: Int,
        expectedParameter: String,
    ) = runTest {
        // Given
        val engine = engineAnswering(savedResponse(FIRST_PAGE))
        val expectedValue = "A".repeat(length)

        // When
        callTool(engine, hungary + (argument to JsonPrimitive(expectedValue)))

        // Then
        assertEquals(expectedValue, engine.requestHistory.single().url.parameters[expectedParameter])
    }

    @Test
    fun `when region code is as long as allowed then request it`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse(FIRST_PAGE))
        val longestRegion = "HU-" + "A".repeat(10)

        // When
        callTool(engine, arguments("region" to longestRegion))

        // Then
        assertEquals("/api/regions/$longestRegion/airports", engine.requestHistory.single().url.encodedPath)
    }

    @ParameterizedTest(name = "arguments {0} are refused")
    @ArgumentsSource(InvalidSearchArgumentsProvider::class)
    fun `when arguments are invalid then explain it without a request`(
        arguments: JsonObject?,
        expectedText: String,
    ) = runTest {
        // Given
        val engine = engineAnswering(savedResponse(FIRST_PAGE))

        // When
        val actualResult = callTool(engine, arguments)

        // Then
        assertError(expectedText, actualResult)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @ParameterizedTest(name = "status {0} for {1} is explained")
    @ArgumentsSource(SearchFailureArgumentsProvider::class)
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
    fun `when API ignores the cursor then return an error instead of the first page`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse(FIRST_PAGE))
        val expectedText = "airportsapi.com did not accept the cursor. Pass on the nextCursor of the previous page " +
            "unchanged, or leave out the cursor to start again from the first page."

        // When
        val actualResult = callTool(engine, hungary + ("cursor" to JsonPrimitive("garbage")))

        // Then
        assertError(expectedText, actualResult)
    }

    @Test
    fun `when tool is added then its input schema offers every argument and requires none`() {
        // Given
        val expectedArguments = setOf("name", "mainCode", "type", "country", "region", "limit", "cursor")

        // When
        val actualSchema = registeredTool { addSearchAirportsTool(it) }.inputSchema

        // Then
        assertEquals(expectedArguments, actualSchema.properties?.keys)
        assertTrue(actualSchema.required.isNullOrEmpty())
    }

    @Test
    fun `when tool is added then its input schema lists the types and the limits`() {
        // When
        val actualProperties = checkNotNull(registeredTool { addSearchAirportsTool(it) }.inputSchema.properties)

        // Then
        assertLength(2..100, actualProperties.getValue("name"))
        assertLength(2..10, actualProperties.getValue("mainCode"))
        val actualTypes = actualProperties.getValue("type").jsonObject.getValue("enum").jsonArray
        val actualLimit = actualProperties.getValue("limit").jsonObject
        assertEquals(7, actualTypes.size)
        assertTrue(JsonPrimitive("large_airport") in actualTypes)
        assertEquals(listOf("1", "100", "30"), listOf("minimum", "maximum", "default").map {
            actualLimit.getValue(it).jsonPrimitive.content
        })
    }

    @Test
    fun `when airports are found then structured content matches the output schema`() = runTest {
        // Given
        val outputSchema = registeredTool { addSearchAirportsTool(it) }.outputSchema

        // When
        val actualResult = callTool(engineAnswering(savedResponse(FIRST_PAGE)), hungary)

        // Then
        assertPageMatchesSchema(outputSchema, actualResult.structuredContent, listName = "airports")
    }

    private suspend fun callTool(engine: MockEngine, arguments: JsonObject?): CallToolResult =
        AirportsApi(engine, TEST_USER_AGENT).use { searchAirports(it, arguments) }
}

private val hungary = arguments("country" to "HU")

class NoMatchesArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(arguments("country" to "HU"), "No airport matches all of these filters."),
        Arguments.of(
            arguments("name" to "Malaga"),
            "No airport matches all of these filters. The name must be a part of the official name, with its " +
                "accents: Málaga, not Malaga.",
        ),
        Arguments.of(
            arguments("name" to "Málaga"),
            "No airport matches all of these filters. The name must be a part of the official name, with its " +
                "accents: Málaga, not Malaga.",
        ),
        Arguments.of(
            arguments("name" to "Örebro"),
            "No airport matches all of these filters. The name must be a part of the official name, with its " +
                "accents: Málaga, not Malaga. airportsapi.com can't find a capital letter with an accent, so search " +
                "for the part after it: rebro for Örebro.",
        ),
        Arguments.of(
            arguments("mainCode" to "BUD"),
            "No airport matches all of these filters. The main code is not the IATA code. For an IATA code, use " +
                "get_airport.",
        ),
    )
}

class ValidLimitArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(null, "30"),
        Arguments.of(JsonNull, "30"),
        Arguments.of(JsonPrimitive(1), "1"),
        Arguments.of(JsonPrimitive(100), "100"),
    )
}

class AcceptedLengthArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("name", 2, "filter[name]"),
        Arguments.of("name", 100, "filter[name]"),
        Arguments.of("mainCode", 2, "filter[code]"),
        Arguments.of("mainCode", 10, "filter[code]"),
        Arguments.of("cursor", 1, "page[cursor]"),
        Arguments.of("cursor", 1000, "page[cursor]"),
    )
}

class InvalidSearchArgumentsProvider : ArgumentsProvider {

    private val noFilter =
        "At least one of these arguments is required: name, mainCode, type, country, region."
    private val badName = """The "name" argument must be 2 to 100 characters without a comma, because """ +
        """airportsapi.com reads a comma as "or"."""
    private val badMainCode = "The \"mainCode\" argument must be 2 to 10 letters, digits or hyphens."
    private val badCountry = "The \"country\" argument must be an ISO code of two letters, for example HU."
    private val badRegion = "The \"region\" argument must be an ISO 3166-2 code, for example HU-BU."
    private val badLimit = "The \"limit\" argument must be a whole number from 1 to 100."
    private val badCursor = "The \"cursor\" argument must be the nextCursor of the previous page, unchanged."

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(null, noFilter),
        Arguments.of(JsonObject(emptyMap()), noFilter),
        Arguments.of(JsonObject(mapOf("country" to JsonNull, "limit" to JsonPrimitive(5))), noFilter),
        Arguments.of(arguments("name" to "Paris, Orly"), badName),
        Arguments.of(arguments("name" to "a"), badName),
        Arguments.of(arguments("name" to ""), badName),
        Arguments.of(arguments("name" to "a".repeat(101)), badName),
        Arguments.of(arguments("name" to "Orly\nParis"), badName),
        Arguments.of(arguments("mainCode" to "LH/BP"), badMainCode),
        Arguments.of(arguments("mainCode" to "A"), badMainCode),
        Arguments.of(arguments("mainCode" to "A".repeat(11)), badMainCode),
        Arguments.of(
            arguments("type" to "large"),
            "The \"type\" argument must be one of large_airport, medium_airport, small_airport, heliport, " +
                "seaplane_base, balloonport, closed.",
        ),
        Arguments.of(arguments("country" to "Hungary"), badCountry),
        Arguments.of(arguments("country" to ".."), badCountry),
        Arguments.of(JsonObject(mapOf("country" to JsonPrimitive(36))), badCountry),
        Arguments.of(arguments("region" to "Budapest"), badRegion),
        Arguments.of(arguments("region" to "HU-../x"), badRegion),
        Arguments.of(arguments("region" to "HU-" + "A".repeat(11)), badRegion),
        Arguments.of(
            arguments("country" to "AT", "region" to "HU-BU"),
            "The region HU-BU is not in the country AT. Correct one of them or leave it out.",
        ),
        Arguments.of(hungary + ("limit" to JsonPrimitive(0)), badLimit),
        Arguments.of(hungary + ("limit" to JsonPrimitive(101)), badLimit),
        Arguments.of(hungary + ("limit" to JsonPrimitive(2.5)), badLimit),
        Arguments.of(hungary + ("limit" to JsonPrimitive("30")), badLimit),
        Arguments.of(hungary + ("cursor" to JsonPrimitive("")), badCursor),
        Arguments.of(hungary + ("cursor" to JsonPrimitive("a b")), badCursor),
        Arguments.of(hungary + ("cursor" to JsonPrimitive("A".repeat(1001))), badCursor),
        Arguments.of(arguments("country" to "Hungary", "cursor" to "a b"), "$badCountry\n$badCursor"),
    )
}

class SearchFailureArgumentsProvider : ArgumentsProvider {

    private val unavailable = "airportsapi.com could not be reached or did not give a usable answer. This does not " +
        "mean that there are no such airports."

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
            arguments("country" to "HU", "region" to "HU-XX"),
            "airportsapi.com has no region under the code HU-XX. It uses ISO 3166-2 codes, for example HU-BU.",
        ),
        Arguments.of(
            404,
            arguments("name" to "Heathrow"),
            "airportsapi.com did not find its list of airports. This does not mean that there are no such airports.",
        ),
        Arguments.of(
            429,
            hungary,
            "airportsapi.com received too many requests. Wait about 60 seconds before trying again.",
        ),
        Arguments.of(500, hungary, "$unavailable Try again later."),
        Arguments.of(
            500,
            hungary + ("cursor" to JsonPrimitive(NEXT_CURSOR)),
            "$unavailable If it keeps failing, start again without the cursor. Try again later.",
        ),
    )
}
