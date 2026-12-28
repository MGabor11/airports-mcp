package io.github.mgabor11.airportsmcp

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.TEST_USER_AGENT
import io.github.mgabor11.airportsmcp.api.engineAnswering
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class AirportsMcpServerTest {

    @Test
    fun `when server is created then it offers every tool`() {
        // Given
        val expectedNames = setOf(
            "get_airport",
            "search_airports",
            "get_country",
            "list_countries",
            "get_region",
            "list_regions",
        )

        // When
        val actualTools = createTools()

        // Then
        assertEquals(expectedNames, actualTools.map { it.name }.toSet())
    }

    @Test
    fun `when server is created then every tool follows the conventions`() {
        // Given
        val expectedAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true)

        // When
        val actualTools = createTools()

        // Then
        actualTools.forEach { tool ->
            assertEquals(expectedAnnotations, tool.annotations, tool.name)
            assertFalse(tool.title.isNullOrBlank(), "${tool.name} has no title")
            assertFalse(tool.description.isNullOrBlank(), "${tool.name} has no description")
            assertNotNull(tool.outputSchema, "${tool.name} has no output schema")
        }
    }

    private fun createTools(): List<Tool> =
        AirportsApi(engineAnswering(body = ""), TEST_USER_AGENT).use { api ->
            createServer(api).tools.values.map { it.tool }
        }
}
