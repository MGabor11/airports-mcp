package io.github.mgabor11.airportsmcp.server

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.tools.SOURCE
import io.github.mgabor11.airportsmcp.tools.addAirportDistanceTool
import io.github.mgabor11.airportsmcp.tools.addGetAirportTool
import io.github.mgabor11.airportsmcp.tools.addGetCountryTool
import io.github.mgabor11.airportsmcp.tools.addGetRegionTool
import io.github.mgabor11.airportsmcp.tools.addListCountriesTool
import io.github.mgabor11.airportsmcp.tools.addListRegionsTool
import io.github.mgabor11.airportsmcp.tools.addSearchAirportsTool
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities

internal const val SERVER_NAME = "airports-mcp"
internal const val SERVER_VERSION = "0.1.0"

/** A client gets this when it connects, and can pass it on to the model. */
private const val INSTRUCTIONS =
    "Airport, country and region data from $SOURCE. This server is unofficial and not affiliated with it. " +
        "The data can be incomplete or out of date, and is not for navigation or flight planning."

/** The server with all its tools. It knows nothing about transports, so each of them can serve the same one. */
internal fun createServer(api: AirportsApi): Server {
    val server = Server(
        serverInfo = Implementation(name = SERVER_NAME, version = SERVER_VERSION),
        options = ServerOptions(
            capabilities = ServerCapabilities(tools = ServerCapabilities.Tools()),
        ),
        instructions = INSTRUCTIONS,
    )
    server.addGetAirportTool(api)
    server.addSearchAirportsTool(api)
    server.addGetCountryTool(api)
    server.addListCountriesTool(api)
    server.addGetRegionTool(api)
    server.addListRegionsTool(api)
    server.addAirportDistanceTool(api)
    return server
}
