package io.github.mgabor11.airportsmcp.transport

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.StdioServerTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import java.io.InputStream
import java.io.OutputStream

/**
 * Serves one client over [input] and [output], and returns when the client disconnects. The defaults are stdin and
 * stdout; a test passes other streams to talk to the server without a process.
 */
internal suspend fun serveStdio(
    server: Server,
    input: InputStream = System.`in`,
    output: OutputStream = System.out,
) {
    val transport = StdioServerTransport(
        input = input.asSource().buffered(),
        output = output.asSink().buffered(),
    )

    // createSession returns as soon as the client can connect, so wait for the close here. The callback is registered
    // first, because a client that disconnects at once could otherwise be missed.
    val closed = CompletableDeferred<Unit>()
    transport.onClose { closed.complete(Unit) }
    server.createSession(transport)
    closed.await()
}
