package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.TEST_USER_AGENT
import io.github.mgabor11.airportsmcp.server.createServer
import io.github.mgabor11.airportsmcp.tools.arguments
import io.github.mgabor11.airportsmcp.tools.text
import io.github.mgabor11.airportsmcp.transport.withHttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.sse.SSE
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/** The server is the same web server as in the installed program, on a free port of this computer. */
internal class HttpClientTest : AirportsMcpServerClientTest() {

    override fun <T> withConnectedClient(api: AirportsApi, block: suspend (Client) -> T): T = runBlocking {
        withHttpServer(createServer(api)) { baseUrl -> withHttpClient(baseUrl, block) }
    }

    @Test
    fun `when two clients call tools at the same time then each gets its own answer`() {
        // Given
        val api = AirportsApi(engineWaitingForRequests(count = 2), TEST_USER_AGENT)

        // When
        val actualTexts = withTwoClients(api) { first, second ->
            listOf(first to "BUD", second to "LHR")
                .map { (client, code) -> async { client.callTool("get_airport", arguments("code" to code)).text() } }
                .awaitAll()
        }

        // Then
        assertTrue(actualTexts[0].startsWith("Budapest Liszt Ferenc International Airport"), actualTexts[0])
        assertTrue(actualTexts[1].startsWith("London Heathrow Airport"), actualTexts[1])
    }

    @Test
    fun `when one client disconnects then the other can still call tools`() {
        // Given
        val api = AirportsApi(engineWaitingForRequests(count = 1), TEST_USER_AGENT)

        // When
        val actualResult = withTwoClients(api) { first, second ->
            first.callTool("get_airport", arguments("code" to "BUD"))
            first.close()
            second.callTool("get_airport", arguments("code" to "LHR"))
        }

        // Then
        assertEquals(false, actualResult.isError)
    }

    private fun <T> withTwoClients(
        api: AirportsApi,
        block: suspend CoroutineScope.(Client, Client) -> T,
    ): T = api.use {
        runBlocking {
            withHttpServer(createServer(api)) { baseUrl ->
                withHttpClient(baseUrl) { first -> withHttpClient(baseUrl) { second -> block(first, second) } }
            }
        }
    }
}

/** Runs [block] with a client that is connected to the server at [baseUrl]. */
internal suspend fun <T> withHttpClient(baseUrl: String, block: suspend (Client) -> T): T =
    HttpClient(Java) { install(SSE) }.use { httpClient ->
        val client = Client(Implementation(name = "http-test", version = "1.0.0"))
        try {
            client.connect(StreamableHttpClientTransport(httpClient, "$baseUrl/mcp"))
            block(client)
        } finally {
            client.close()
        }
    }

/**
 * Answers from the saved samples, but only once [count] requests have arrived. A server that handles one call after
 * the other never gets that far, so its call ends in a timeout.
 */
private fun engineWaitingForRequests(count: Int): MockEngine {
    val arrived = AtomicInteger()
    val allArrived = CompletableDeferred<Unit>()
    return MockEngine { request ->
        if (arrived.incrementAndGet() == count) allArrived.complete(Unit)
        allArrived.await()
        respond(savedSamples.getValue(request.url.encodedPath))
    }
}
