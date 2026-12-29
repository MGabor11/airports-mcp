package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.transport.withHttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.java.Java
import io.ktor.client.plugins.sse.SSE
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import kotlinx.coroutines.runBlocking

/** The server is the same web server as in the installed program, on a free port of this computer. */
internal class HttpClientTest : AirportsMcpServerClientTest() {

    override fun <T> withConnectedClient(api: AirportsApi, block: suspend (Client) -> T): T = runBlocking {
        withHttpServer(createServer(api)) { baseUrl ->
            HttpClient(Java) { install(SSE) }.use { httpClient ->
                val client = Client(Implementation(name = "http-test", version = "1.0.0"))
                try {
                    client.connect(StreamableHttpClientTransport(httpClient, "$baseUrl/mcp"))
                    block(client)
                } finally {
                    client.close()
                }
            }
        }
    }
}
