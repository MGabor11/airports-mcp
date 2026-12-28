package io.github.mgabor11.airportsmcp

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered

fun main() {
    // kotlin-logging, which the SDK uses, prints a startup message to stdout. It reads this setting once, so it has
    // to be set before the first SDK class loads.
    System.setProperty("kotlin-logging.logStartupMessage", "false")

    runBlocking { serveStdio(createServer()) }
}

private fun createServer(): Server {
    val server = Server(
        serverInfo = Implementation(name = "airports-mcp", version = "0.1.0"),
        options = ServerOptions(
            capabilities = ServerCapabilities(tools = ServerCapabilities.Tools()),
        ),
    )
    server.addHelloTool()
    return server
}

/** Serves one client over stdin and stdout, and returns when the client disconnects. */
private suspend fun serveStdio(server: Server) {
    val transport = StdioServerTransport(
        input = System.`in`.asSource().buffered(),
        output = System.out.asSink().buffered(),
    )

    // createSession returns as soon as the client can connect, so wait for the close here. The callback is registered
    // first, because a client that disconnects at once could otherwise be missed.
    val closed = CompletableDeferred<Unit>()
    transport.onClose { closed.complete(Unit) }
    server.createSession(transport)
    closed.await()
}
