package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.TEST_USER_AGENT
import io.github.mgabor11.airportsmcp.api.engineAnsweringPaths
import io.github.mgabor11.airportsmcp.api.savedResponse
import io.github.mgabor11.airportsmcp.tools.allToolNames
import io.github.mgabor11.airportsmcp.tools.arguments
import io.github.mgabor11.airportsmcp.tools.assertMatchesSchema
import io.github.mgabor11.airportsmcp.tools.assertPageMatchesSchema
import io.github.mgabor11.airportsmcp.tools.text
import io.github.mgabor11.airportsmcp.transport.serveStdio
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.nio.channels.Channels
import java.nio.channels.Pipe
import java.util.stream.Stream
import kotlin.time.Duration.Companion.seconds

private val STOP_TIMEOUT = 5.seconds

/**
 * A real MCP client talks to our server over two pipes, which take the place of stdin and stdout. The server runs
 * the same serveStdio as the installed program, and the API answers from the saved samples.
 *
 * This is real input and output, so a broken server could leave a test waiting for ever without the timeout.
 */
@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class AirportsMcpServerClientTest {

    @Test
    fun `when client lists tools then it gets every tool`() {
        // When
        val actualNames = withClientOfSamples { client ->
            client.listTools().tools.map { it.name }.toSet()
        }

        // Then
        assertEquals(allToolNames, actualNames)
    }

    @ParameterizedTest(name = "{0} answers with {2}")
    @ArgumentsSource(ClientToolCallArgumentsProvider::class)
    fun `when client calls tool then it gets a success that matches the output schema`(
        toolName: String,
        toolArguments: JsonObject,
        expectedText: String,
        listName: String?,
    ) {
        // When
        val (actualResult, actualTool) = withClientOfSamples { client ->
            client.callTool(toolName, toolArguments) to client.listTools().tools.single { it.name == toolName }
        }

        // Then
        assertEquals(false, actualResult.isError)
        assertTrue(actualResult.text().contains(expectedText), actualResult.text())
        if (listName == null) {
            assertMatchesSchema(actualTool.outputSchema, actualResult.structuredContent)
        } else {
            assertPageMatchesSchema(actualTool.outputSchema, actualResult.structuredContent, listName)
        }
    }

    @Test
    fun `when client calls tool with unknown code then it gets an error result`() {
        // When
        val actualResult = withClientOfSamples { client ->
            client.callTool("get_airport", arguments("code" to "ZZZZ"))
        }

        // Then
        assertEquals(true, actualResult.isError)
        assertTrue(actualResult.text().contains("has no airport under the code ZZZZ"), actualResult.text())
    }
}

/** One call of every tool: its name and arguments, a part of the text, and the name of its list if it gives one. */
class ClientToolCallArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of(
            "get_airport",
            arguments("code" to "BUD"),
            "Budapest Liszt Ferenc International Airport",
            null,
        ),
        Arguments.of(
            "search_airports",
            arguments("country" to "HU"),
            "Budapest Liszt Ferenc International Airport",
            "airports",
        ),
        Arguments.of("get_country", arguments("code" to "HU"), "Hungary", null),
        Arguments.of("list_countries", arguments("name" to "united"), "United Kingdom", "countries"),
        Arguments.of("get_region", arguments("code" to "HU-BU"), "Budapest (capital city)", null),
        Arguments.of("list_regions", arguments("country" to "HU"), "Baranya County", "regions"),
        Arguments.of(
            "airport_distance",
            arguments("from" to "BUD", "to" to "LHR"),
            "Budapest Liszt Ferenc International Airport (LHBP) to London Heathrow Airport (EGLL): 1489.5 km",
            null,
        ),
    )
}

/** Runs [block] with a client of our server, which answers from the saved samples of the real API. */
private fun <T> withClientOfSamples(block: suspend (Client) -> T): T =
    AirportsApi(engineAnsweringPaths(savedSamples), TEST_USER_AGENT).use { api ->
        withConnectedClient(api, block)
    }

/**
 * Connects a client to a server with [api] through two pipes, and runs [block]. Afterwards it disconnects the client,
 * and fails if that doesn't end the server: the installed program would keep running without a client.
 */
private fun <T> withConnectedClient(api: AirportsApi, block: suspend (Client) -> T): T = runBlocking {
    val toServer = Pipe.open()
    val toClient = Pipe.open()
    try {
        val serving = launch(Dispatchers.IO) {
            serveStdio(
                server = createServer(api),
                input = Channels.newInputStream(toServer.source()),
                output = Channels.newOutputStream(toClient.sink()),
            )
        }
        val client = Client(Implementation(name = "pipe-test", version = "1.0.0"))
        val transport = StdioClientTransport(
            input = Channels.newInputStream(toClient.source()).asSource().buffered(),
            output = Channels.newOutputStream(toServer.sink()).asSink().buffered(),
        )
        val result = try {
            client.connect(transport)
            block(client)
        } finally {
            client.close()
        }
        // Only the client may close the pipe to the server before this, or it would prove nothing.
        checkNotNull(withTimeoutOrNull(STOP_TIMEOUT) { serving.join() }) {
            "The server kept running after the client disconnected"
        }
        result
    } finally {
        listOf(toServer.source(), toServer.sink(), toClient.source(), toClient.sink()).forEach { it.close() }
    }
}

private suspend fun Client.callTool(name: String, arguments: JsonObject): CallToolResult =
    callTool(CallToolRequest(CallToolRequestParams(name = name, arguments = arguments)))

/** The saved answers of the real API, by the path that asks for them. */
private val savedSamples = mapOf(
    "/api/airports/BUD" to savedResponse("airport-lhbp.json"),
    "/api/airports/LHR" to savedResponse("airport-egll.json"),
    "/api/countries/HU/airports" to savedResponse("airports-hu-large-page-1.json"),
    "/api/countries/HU" to savedResponse("country-hu.json"),
    "/api/countries" to savedResponse("countries-united.json"),
    "/api/regions/HU-BU" to savedResponse("region-hu-bu.json"),
    "/api/countries/HU/regions" to savedResponse("regions-hu.json"),
)
