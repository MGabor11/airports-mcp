package io.github.mgabor11.airportsmcp.tools

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import io.modelcontextprotocol.kotlin.sdk.types.error
import io.modelcontextprotocol.kotlin.sdk.types.success
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private const val NAME_ARGUMENT = "name"

/** Tells the model which arguments the tool takes. The SDK doesn't check calls against it, so [hello] does. */
private val helloInputSchema = ToolSchema(
    properties = buildJsonObject {
        putJsonObject(NAME_ARGUMENT) {
            put("type", "string")
            put("description", "The name of the person to greet, for example Ada.")
        }
    },
    required = listOf(NAME_ARGUMENT),
)

fun Server.addHelloTool() {
    addTool(
        name = "hello",
        description = "Greets a person by name. Use it to check that the airports server is connected and working.",
        inputSchema = helloInputSchema,
        // Hints for the client: the tool changes nothing and contacts nothing outside this server.
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = false),
    ) { request -> hello(request.arguments) }
}

/** Kept apart from the MCP registration, so a test can call it without a server. */
internal fun hello(arguments: JsonObject?): CallToolResult {
    val name = (arguments?.get(NAME_ARGUMENT) as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.trim()

    return if (name.isNullOrEmpty()) {
        CallToolResult.error("The \"$NAME_ARGUMENT\" argument is required and must be a non-empty text.")
    } else {
        CallToolResult.success("Hello, $name!")
    }
}
