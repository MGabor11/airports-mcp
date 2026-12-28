package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.tools.addHelloTool
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities

/** The server with all its tools. It knows nothing about transports, so each of them can serve the same one. */
internal fun createServer(): Server {
    val server = Server(
        serverInfo = Implementation(name = "airports-mcp", version = "0.1.0"),
        options = ServerOptions(
            capabilities = ServerCapabilities(tools = ServerCapabilities.Tools()),
        ),
    )
    server.addHelloTool()
    return server
}
