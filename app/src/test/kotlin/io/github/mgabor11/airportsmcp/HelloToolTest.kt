package io.github.mgabor11.airportsmcp

import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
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
