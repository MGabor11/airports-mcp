package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.TEST_USER_AGENT
import io.github.mgabor11.airportsmcp.api.engineAnswering
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull

/** The tool that [addTool] registers, as a client would see it. */
internal fun registeredTool(addTool: Server.(AirportsApi) -> Unit): Tool {
    val server = Server(
        serverInfo = Implementation(name = "test-server", version = "1.0.0"),
        options = ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools())),
    )
    AirportsApi(engineAnswering(body = ""), TEST_USER_AGENT).use { server.addTool(it) }
    return server.tools.values.single().tool
}

internal fun assertError(expectedText: String, actualResult: CallToolResult) {
    assertEquals(listOf(TextContent(expectedText)), actualResult.content)
    assertEquals(true, actualResult.isError)
    assertNull(actualResult.structuredContent)
}

internal fun CallToolResult.text(): String = (content.single() as TextContent).text
