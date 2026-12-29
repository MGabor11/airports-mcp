package io.github.mgabor11.airportsmcp.realapi

import io.github.mgabor11.airportsmcp.InstalledServer
import io.github.mgabor11.airportsmcp.tools.allToolNames
import io.github.mgabor11.airportsmcp.tools.arguments
import io.github.mgabor11.airportsmcp.tools.plus
import io.github.mgabor11.airportsmcp.tools.text
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

/** The JUnit tag that keeps these tests out of `./gradlew build`. The same as in app/build.gradle.kts. */
internal const val REAL_API = "real-api"

private const val MAX_PAGES = 5

/**
 * Calls every tool of the installed server, which asks the real API. The data changes, so this only checks facts that
 * should stay true.
 *
 * It needs runBlocking: runTest skips waiting time, so the timeouts of the client would fire at once.
 */
@Tag(REAL_API)
@Timeout(60)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ToolsRealApiTest {

    private lateinit var server: InstalledServer

    @BeforeAll
    fun connect() {
        server = InstalledServer.connect()
    }

    @AfterAll
    fun disconnect() {
        if (::server.isInitialized) server.close()
    }

    @Test
    fun `when client asks for the tools then it sees all of them`() = runBlocking {
        // When
        val actualTools = server.client.listTools().tools

        // Then
        assertEquals(allToolNames, actualTools.map { it.name }.toSet())
    }

    @ParameterizedTest(name = "{0} {1} returns {2}")
    @ArgumentsSource(StableFactsArgumentsProvider::class)
    fun `when tool is called then it returns the known facts`(
        toolName: String,
        arguments: JsonObject,
        expectedFacts: String,
    ) = runBlocking {
        // When
        val actualResult = server.callTool(toolName, arguments)

        // Then
        val actualContent = actualResult.successContent()
        val hasFacts = actualContent.contains(Json.parseToJsonElement(expectedFacts))
        assertTrue(hasFacts, "$expectedFacts not in $actualContent")
    }

    @Test
    fun `when distance is calculated then it is a plausible straight line`() = runBlocking {
        // Given
        val expectedKilometres = 1480.0..1500.0

        // When
        val actualResult = server.callTool("airport_distance", arguments("from" to "BUD", "to" to "LHR"))

        // Then
        val actualContent = actualResult.successContent()
        val actualKilometres = actualContent.getValue("distanceKilometres").jsonPrimitive.double
        assertTrue(actualKilometres in expectedKilometres, "$actualKilometres km")
        assertTrue(actualContent.text("note").contains("straight-line"), actualContent.text("note"))
    }

    @Test
    fun `when both codes are unknown then the error names both`() = runBlocking {
        // When
        val actualResult = server.callTool("airport_distance", arguments("from" to "ZZZZ", "to" to "YYYY"))

        // Then
        assertEquals(true, actualResult.isError)
        listOf("ZZZZ", "YYYY").forEach { code ->
            assertTrue(actualResult.text().contains("no airport under the code $code"), actualResult.text())
        }
    }

    @Test
    fun `when nothing matches then the structured content says what to try next`() = runBlocking {
        // Given
        // No airport has this name, so the list stays empty even if the API learns to find capitals with an accent.
        val inventedName = "Öqxzvj"

        // When
        val actualResult = server.callTool("search_airports", arguments("name" to inventedName))

        // Then
        val actualContent = actualResult.successContent()
        assertEquals(JsonArray(emptyList()), actualContent["airports"])
        assertTrue(actualContent.text("note").contains("rebro for Örebro"), actualContent.text("note"))
    }

    @Test
    fun `when list is longer than a page then the cursor leads through all of it`() = runBlocking {
        // Given
        val firstRequest = arguments("country" to "HU")
        val actualPages = mutableListOf<List<String>>()
        var cursor: String? = null

        // When
        do {
            val request = cursor?.let { firstRequest + ("cursor" to JsonPrimitive(it)) } ?: firstRequest
            val content = server.callTool("list_regions", request).successContent()
            actualPages += content.getValue("regions").jsonArray.map { it.jsonObject.text("code") }
            cursor = content["nextCursor"]?.jsonPrimitive?.content
        } while (cursor != null && actualPages.size < MAX_PAGES)

        // Then
        val actualCodes = actualPages.flatten()
        assertNull(cursor, "Hungary has more than $MAX_PAGES pages of regions")
        assertTrue(actualPages.size > 1, "everything came on one page")
        assertEquals(actualCodes.distinct(), actualCodes)
    }
}

private fun CallToolResult.successContent(): JsonObject {
    assertEquals(false, isError, text())
    return checkNotNull(structuredContent) { "no structured content" }
}

private fun JsonObject.text(name: String): String = getValue(name).jsonPrimitive.content

/** Whether everything in [expected] is also here. This may have more fields, and a list may have more items. */
private fun JsonElement.contains(expected: JsonElement): Boolean = when (expected) {
    is JsonObject -> this is JsonObject && expected.all { (name, value) -> this[name]?.contains(value) == true }
    is JsonArray -> this is JsonArray && expected.all { item -> any { it.contains(item) } }
    else -> this == expected
}

class StableFactsArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> = Stream.of(
        Arguments.of("get_airport", arguments("code" to "LHBP"), """{"iataCode":"BUD","country":{"code":"HU"}}"""),
        Arguments.of(
            "search_airports",
            arguments("country" to "HU", "type" to "large_airport"),
            """{"airports":[{"code":"LHBP"}]}""",
        ),
        Arguments.of("get_country", arguments("code" to "HU"), """{"name":"Hungary","continent":"EU"}"""),
        Arguments.of("list_countries", arguments("name" to "Turkey"), """{"countries":[{"code":"TR"}]}"""),
        Arguments.of("get_region", arguments("code" to "HU-BU"), """{"country":{"code":"HU"}}"""),
        Arguments.of(
            "list_regions",
            arguments("country" to "HU") + ("limit" to JsonPrimitive(100)),
            """{"regions":[{"code":"HU-BU"}]}""",
        ),
    )
}
