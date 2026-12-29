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

class GetRegionToolTest {

    @Test
    fun `when region exists then return its facts as text`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse("region-hu-bu.json"))
        val expectedText = """
            Budapest (capital city)
            Code: HU-BU
            Country: Hungary (HU)
            Source: airportsapi.com
        """.trimIndent()

        // When
        val actualResult = callTool(engine, arguments("code" to "HU-BU"))

        // Then
        assertEquals(expectedText, actualResult.text())
        assertEquals(false, actualResult.isError)
    }

    @Test
    fun `when region exists then return the same facts as structured content`() = runTest {
        // Given
        val engine = engineAnswering(savedResponse("region-hu-bu.json"))
        val outputSchema = registeredTool { addGetRegionTool(it) }.outputSchema
        val expectedContent = Json.parseToJsonElement(
            """
            {
                "name": "Budapest (capital city)",
                "code": "HU-BU",
                "country": {"code": "HU", "name": "Hungary"},
                "source": "airportsapi.com"
            }
            """,
        )

        // When
        val actualResult = callTool(engine, arguments("code" to "HU-BU"))

        // Then
        assertEquals(expectedContent, actualResult.structuredContent)
        assertMatchesSchema(outputSchema, actualResult.structuredContent)
    }

    @Test
    fun `when API leaves out the country then return region without it`() = runTest {
        // Given
        val body = """{"data":{"attributes":{"name":"Somewhere","code":"XA-1"}}}"""
        val outputSchema = registeredTool { addGetRegionTool(it) }.outputSchema

        // When
        val actualResult = callTool(engineAnswering(body), arguments("code" to "XA-1"))

        // Then
        assertEquals("Somewhere\nCode: XA-1\nSource: airportsapi.com", actualResult.text())
        assertMatchesSchema(outputSchema, actualResult.structuredContent)
    }

    @ParameterizedTest(name = "code ''{0}'' is requested as {1}")
    @ArgumentsSource(ValidRegionCodeArgumentsProvider::class)
    fun `when code is valid then request it in upper case`(code: String, expectedCode: String) = runTest {
        // Given
        val engine = engineAnswering(savedResponse("region-hu-bu.json"))

        // When
        callTool(engine, arguments("code" to code))

        // Then
        assertEquals("/api/regions/$expectedCode", engine.requestHistory.single().url.encodedPath)
    }

    @ParameterizedTest(name = "arguments {0} are refused")
    @ArgumentsSource(InvalidRegionCodeArgumentsProvider::class)
    fun `when code is missing or invalid then return error without a request`(arguments: JsonObject?) = runTest {
        // Given
        val engine = engineAnswering(savedResponse("region-hu-bu.json"))
        val expectedText =
            """The "code" argument is required and must be an ISO 3166-2 code, for example HU-BU."""

        // When
        val actualResult = callTool(engine, arguments)

        // Then
        assertError(expectedText, actualResult)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @ParameterizedTest(name = "status {0} is explained")
    @ArgumentsSource(RegionFailureArgumentsProvider::class)
    fun `when API answers with an error status then explain it`(status: Int, expectedText: String) = runTest {
        // Given
        val engine = engineAnswering(body = "<html>Error</html>", status = HttpStatusCode.fromValue(status))

        // When
        val actualResult = callTool(engine, arguments("code" to "HU-XX"))

        // Then
        assertError(expectedText, actualResult)
    }

    @Test
    fun `when tool is added then its input schema requires only the code`() {
        // When
        val actualSchema = registeredTool { addGetRegionTool(it) }.inputSchema

        // Then
        assertEquals(setOf("code"), actualSchema.properties?.keys)
        assertEquals(listOf("code"), actualSchema.required)
    }

    private suspend fun callTool(engine: MockEngine, arguments: JsonObject?): CallToolResult =
        AirportsApi(engine, TEST_USER_AGENT).use { getRegion(it, arguments) }
}

class ValidRegionCodeArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("HU-BU", "HU-BU"),
        Arguments.of(" us-ca ", "US-CA"),
        Arguments.of("AT-9", "AT-9"),
        Arguments.of("GB-U-A", "GB-U-A"),
    )
}

class InvalidRegionCodeArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(null),
        Arguments.of(JsonObject(mapOf("code" to JsonNull))),
        Arguments.of(JsonObject(mapOf("code" to JsonPrimitive(9)))),
        Arguments.of(arguments("code" to "")),
        Arguments.of(arguments("code" to "HU")),
        Arguments.of(arguments("code" to "HU-")),
        Arguments.of(arguments("code" to "Budapest")),
        Arguments.of(arguments("code" to "HU-../x")),
    )
}

class RegionFailureArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(
            404,
            "airportsapi.com has no region under the code HU-XX. It uses ISO 3166-2 codes, for example HU-BU.",
        ),
        Arguments.of(429, "airportsapi.com received too many requests. Wait about 60 seconds before trying again."),
        Arguments.of(
            503,
            "airportsapi.com could not be reached or did not give a usable answer. This says nothing about whether " +
                "the code HU-XX exists. Try again later.",
        ),
    )
}
