package io.github.mgabor11.airportsmcp.e2e

import io.github.mgabor11.airportsmcp.endsByItself
import io.github.mgabor11.airportsmcp.startInstalledServer
import io.github.mgabor11.airportsmcp.tools.text
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout

private const val CALL_ID = 2

/**
 * Reads the raw output of the server. The client of the MCP SDK skips a line it can't read, so a test with that client
 * would not notice a stray println, but another client may break on it.
 */
@Tag(E2E)
// In a thread of its own, because nothing can interrupt a thread that waits for a line of the server.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class StdioE2eTest {

    private lateinit var api: FakeApi
    private lateinit var process: Process

    @BeforeEach
    fun start() {
        api = FakeApi()
        process = startInstalledServer(environment = api.environment)
    }

    @AfterEach
    fun stop() {
        api.use { if (::process.isInitialized) process.destroyForcibly().waitFor() }
    }

    @Test
    fun `when client calls a tool and disconnects then stdout has only messages and the server ends`() {
        // Given
        val messages = listOf(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",""" +
                """"capabilities":{},"clientInfo":{"name":"e2e-test","version":"1.0.0"}}}""",
            """{"jsonrpc":"2.0","method":"notifications/initialized"}""",
            """{"jsonrpc":"2.0","id":$CALL_ID,"method":"tools/call",""" +
                """"params":{"name":"get_airport","arguments":{"code":"BUD"}}}""",
        )
        val output = process.inputReader()
        val actualLines = mutableListOf<String>()

        // When
        process.outputWriter().use { input ->
            messages.forEach { input.appendLine(it) }
            input.flush()
            // Disconnecting earlier would cancel the call.
            do {
                val line = output.readLine()?.also { actualLines += it }
            } while (line != null && line.toMessage()?.get("id") != JsonPrimitive(CALL_ID))
        }
        actualLines += output.readLines()
        val actuallyEnded = process.endsByItself()
        val actualAnswer = actualLines.mapNotNull { it.toMessage() }.single { it["id"] == JsonPrimitive(CALL_ID) }
        val actualResult = McpJson.decodeFromJsonElement<CallToolResult>(actualAnswer.getValue("result"))

        // Then
        assertEquals(emptyList<String>(), actualLines.filter { it.toMessage() == null }, "not a message")
        assertEquals(false, actualResult.isError, actualResult.text())
        assertTrue(actualResult.text().startsWith("Budapest Liszt Ferenc International Airport"), actualResult.text())
        assertTrue(actuallyEnded, "the server kept running")
        assertEquals(0, process.exitValue())
    }
}

/** Returns null if this is not a JSON-RPC message. */
private fun String.toMessage(): JsonObject? = try {
    (Json.parseToJsonElement(this) as? JsonObject)?.takeIf { it["jsonrpc"] == JsonPrimitive("2.0") }
} catch (_: SerializationException) {
    null
}
