package io.github.mgabor11.airportsmcp.tools

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class HelloToolTest {

    @Test
    fun `when name is given then return greeting`() {
        // Given
        val arguments = JsonObject(mapOf("name" to JsonPrimitive("Ada")))

        // When
        val actualResult = hello(arguments)

        // Then
        assertResult(expectedText = "Hello, Ada!", expectedIsError = false, actualResult)
    }

    @Test
    fun `when name has spaces around it then greet without them`() {
        // Given
        val arguments = JsonObject(mapOf("name" to JsonPrimitive("  Ada ")))

        // When
        val actualResult = hello(arguments)

        // Then
        assertResult(expectedText = "Hello, Ada!", expectedIsError = false, actualResult)
    }

    @Test
    fun `when there are no arguments then return error`() {
        // When
        val actualResult = hello(arguments = null)

        // Then
        assertNameError(actualResult)
    }

    @Test
    fun `when name is missing then return error`() {
        // Given
        val arguments = JsonObject(emptyMap())

        // When
        val actualResult = hello(arguments)

        // Then
        assertNameError(actualResult)
    }

    @Test
    fun `when name is blank then return error`() {
        // Given
        val arguments = JsonObject(mapOf("name" to JsonPrimitive("   ")))

        // When
        val actualResult = hello(arguments)

        // Then
        assertNameError(actualResult)
    }

    @Test
    fun `when name is null then return error`() {
        // Given
        val arguments = JsonObject(mapOf("name" to JsonNull))

        // When
        val actualResult = hello(arguments)

        // Then
        assertNameError(actualResult)
    }

    @Test
    fun `when name is a number then return error`() {
        // Given
        val arguments = JsonObject(mapOf("name" to JsonPrimitive(42)))

        // When
        val actualResult = hello(arguments)

        // Then
        assertNameError(actualResult)
    }

    @Test
    fun `when tool is added then server offers hello with a description`() {
        // Given
        val server = createServerWithTools()

        // When
        server.addHelloTool()

        // Then
        assertEquals(setOf("hello"), server.tools.keys)
        assertFalse(server.helloTool().description.isNullOrBlank())
    }

    @Test
    fun `when tool is added then its schema requires name as a string`() {
        // Given
        val server = createServerWithTools()

        // When
        server.addHelloTool()

        // Then
        val actualSchema = server.helloTool().inputSchema
        assertEquals(listOf("name"), actualSchema.required)
        assertEquals(setOf("name"), actualSchema.properties?.keys)
        assertEquals(JsonPrimitive("string"), actualSchema.properties?.get("name")?.jsonObject?.get("type"))
    }

    @Test
    fun `when tool is added then it is marked as read-only and closed-world`() {
        // Given
        val server = createServerWithTools()
        val expectedAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = false)

        // When
        server.addHelloTool()

        // Then
        assertEquals(expectedAnnotations, server.helloTool().annotations)
    }

    private fun createServerWithTools() = Server(
        serverInfo = Implementation(name = "test-server", version = "1.0.0"),
        options = ServerOptions(capabilities = ServerCapabilities(tools = ServerCapabilities.Tools())),
    )

    private fun Server.helloTool(): Tool = tools.getValue("hello").tool

    private fun assertNameError(actualResult: CallToolResult) = assertResult(
        expectedText = "The \"name\" argument is required and must be a non-empty text.",
        expectedIsError = true,
        actualResult,
    )

    private fun assertResult(expectedText: String, expectedIsError: Boolean, actualResult: CallToolResult) {
        assertEquals(listOf(TextContent(expectedText)), actualResult.content)
        assertEquals(expectedIsError, actualResult.isError)
    }
}
