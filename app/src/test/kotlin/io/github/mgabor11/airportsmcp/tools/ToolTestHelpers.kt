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
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue

/** Every tool a client should see. */
internal val allToolNames = setOf(
    "get_airport",
    "search_airports",
    "get_country",
    "list_countries",
    "get_region",
    "list_regions",
    "airport_distance",
)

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

/** Arguments that are all text. */
internal fun arguments(vararg values: Pair<String, String>) =
    JsonObject(values.associate { (name, value) -> name to JsonPrimitive(value) })

internal operator fun JsonObject.plus(argument: Pair<String, JsonElement>) = JsonObject(toMap() + argument)

/** Checks the lengths that the schema of a text argument tells the model. */
internal fun assertLength(expectedLength: IntRange, schema: JsonElement) {
    val (minimum, maximum) = listOf("minLength", "maxLength").map { schema.jsonObject.getValue(it).jsonPrimitive.int }
    assertEquals(expectedLength, minimum..maximum)
}

/** Checks that [content] has every field [schema] requires, and none that it doesn't describe. */
internal fun assertMatchesSchema(schema: ToolSchema?, content: JsonObject?) {
    val properties = checkNotNull(schema?.properties)
    assertFields(schema.required.orEmpty(), properties, checkNotNull(content))
}

/** The same for a page: its own fields, and those of each item in the list called [listName]. */
internal fun assertPageMatchesSchema(schema: ToolSchema?, content: JsonObject?, listName: String) {
    assertMatchesSchema(schema, content)
    val itemSchema = checkNotNull(schema?.properties).getValue(listName).jsonObject.getValue("items").jsonObject
    val required = itemSchema.getValue("required").jsonArray.map { it.jsonPrimitive.content }
    val items = checkNotNull(content).getValue(listName).jsonArray
    assertTrue(items.isNotEmpty(), "there is no item to check")
    items.forEach { assertFields(required, itemSchema.getValue("properties").jsonObject, it.jsonObject) }
}

/** Checks an empty page: a success that gives the hint in the text, and also to a client that skips the text. */
internal fun assertNoMatches(
    expectedHint: String,
    listName: String,
    schema: ToolSchema?,
    actualResult: CallToolResult,
) {
    val expectedContent = buildJsonObject {
        put(listName, JsonArray(emptyList()))
        put("note", expectedHint)
        put("source", "airportsapi.com")
    }
    assertEquals("$expectedHint\nSource: airportsapi.com", actualResult.text())
    assertEquals(false, actualResult.isError)
    assertEquals(expectedContent, actualResult.structuredContent)
    assertMatchesSchema(schema, actualResult.structuredContent)
}

private fun assertFields(required: List<String>, properties: JsonObject, content: JsonObject) {
    assertTrue(content.keys.containsAll(required), "a required field is missing: ${content.keys}")
    assertTrue(properties.keys.containsAll(content.keys), "a field is not in the schema: ${content.keys}")
}
