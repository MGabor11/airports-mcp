package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.TEST_USER_AGENT
import io.github.mgabor11.airportsmcp.api.engineAnswering
import io.github.mgabor11.airportsmcp.tools.arguments
import io.ktor.http.HttpStatusCode
import io.modelcontextprotocol.kotlin.sdk.server.ClientConnection
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.lang.reflect.Proxy
import java.util.stream.Stream

class AirportsMcpServerTest {

    @Test
    fun `when server is created then it offers every tool`() {
        // Given
        val expectedNames = setOf(
            "get_airport",
            "search_airports",
            "get_country",
            "list_countries",
            "get_region",
            "list_regions",
            "airport_distance",
        )

        // When
        val actualTools = createTools()

        // Then
        assertEquals(expectedNames, actualTools.map { it.name }.toSet())
    }

    @Test
    fun `when server is created then every tool follows the conventions`() {
        // Given
        val expectedAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true)

        // When
        val actualTools = createTools()

        // Then
        actualTools.forEach { tool ->
            assertEquals(expectedAnnotations, tool.annotations, tool.name)
            assertFalse(tool.title.isNullOrBlank(), "${tool.name} has no title")
            assertFalse(tool.description.isNullOrBlank(), "${tool.name} has no description")
            assertNotNull(tool.outputSchema, "${tool.name} has no output schema")
        }
    }

    @ParameterizedTest(name = "{0} requests {2}")
    @ArgumentsSource(ToolRequestArgumentsProvider::class)
    fun `when tool is called through the server then it sends its own requests`(
        toolName: String,
        arguments: JsonObject,
        expectedPaths: List<String>,
    ) = runTest {
        // Given
        val engine = engineAnswering(body = "", status = HttpStatusCode.NotFound)
        val request = CallToolRequest(CallToolRequestParams(name = toolName, arguments = arguments))

        // When
        AirportsApi(engine, TEST_USER_AGENT).use { api ->
            val handler = createServer(api).tools.getValue(toolName).handler
            unusedConnection.handler(request)
        }

        // Then
        // Sorted, because a tool may send its requests at the same time.
        assertEquals(expectedPaths, engine.requestHistory.map { it.url.encodedPath }.sorted())
    }

    private fun createTools(): List<Tool> =
        AirportsApi(engineAnswering(body = ""), TEST_USER_AGENT).use { api ->
            createServer(api).tools.values.map { it.tool }
        }
}

/** The SDK hands every tool a connection to the client. Ours don't use it, so any call to it fails the test. */
private val unusedConnection = Proxy.newProxyInstance(
    ClientConnection::class.java.classLoader,
    arrayOf(ClientConnection::class.java),
) { _, method, _ -> error("A tool called ${method.name} on the client connection") } as ClientConnection

class ToolRequestArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("get_airport", arguments("code" to "BUD"), listOf("/api/airports/BUD")),
        Arguments.of("search_airports", arguments("country" to "HU"), listOf("/api/countries/HU/airports")),
        Arguments.of("get_country", arguments("code" to "HU"), listOf("/api/countries/HU")),
        Arguments.of("list_countries", arguments("name" to "Hungary"), listOf("/api/countries")),
        Arguments.of("get_region", arguments("code" to "HU-BU"), listOf("/api/regions/HU-BU")),
        Arguments.of("list_regions", arguments("country" to "HU"), listOf("/api/countries/HU/regions")),
        Arguments.of(
            "airport_distance",
            arguments("from" to "LHR", "to" to "BUD"),
            listOf("/api/airports/BUD", "/api/airports/LHR"),
        ),
    )
}
