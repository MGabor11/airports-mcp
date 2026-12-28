package io.github.mgabor11.airportsmcp.transport

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered

/** Serves one client over stdin and stdout, and returns when the client disconnects. */
internal suspend fun serveStdio(server: Server) {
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
