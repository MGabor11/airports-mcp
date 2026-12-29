package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.server.createServer
import io.github.mgabor11.airportsmcp.transport.serveStdio
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import java.nio.channels.Channels
import java.nio.channels.Pipe
import kotlin.time.Duration.Companion.seconds

private val STOP_TIMEOUT = 5.seconds

/**
 * Two pipes take the place of stdin and stdout, and the server runs the same serveStdio as the installed program.
 */
internal class StdioClientTest : AirportsMcpServerClientTest() {

    /** Fails if disconnecting the client doesn't end the server: the program would keep running without a client. */
    override fun <T> withConnectedClient(api: AirportsApi, block: suspend (Client) -> T): T = runBlocking {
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
}
