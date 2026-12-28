package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.ApiResult
import io.github.mgabor11.airportsmcp.api.Region
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val getRegionInputSchema = ToolSchema(
    properties = buildJsonObject {
        putProperty(CODE_ARGUMENT, "string", "The region's ISO 3166-2 code, for example HU-BU for Budapest.")
    },
    required = listOf(CODE_ARGUMENT),
)

private val getRegionOutputSchema = ToolSchema(
    properties = buildJsonObject {
        putRegionSchema()
        putProperty("source", "string", "Where the data comes from.")
    },
    required = requiredRegionFields + "source",
)

internal fun Server.addGetRegionTool(api: AirportsApi) {
    addTool(
        name = "get_region",
        title = "Get region",
        description = "Looks up one region of a country, such as a state, province or county, by its ISO 3166-2 code " +
            "and returns its name and country. Use it when you have a code such as US-CA and need to know which " +
            "region it is. To find a code by the region's name, use list_regions. For the airports in a region, use " +
            "search_airports.",
        inputSchema = getRegionInputSchema,
        outputSchema = getRegionOutputSchema,
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true),
    ) { request -> getRegion(api, request.arguments) }
}

/** Kept apart from the MCP registration, so a test can call it without a server. */
internal suspend fun getRegion(api: AirportsApi, arguments: JsonObject?): CallToolResult {
    val reader = ToolArguments(arguments)
    // Without a code there always is an error, but the compiler can't know that.
    val code = reader.requiredRegion(CODE_ARGUMENT) ?: return checkNotNull(reader.error())

    return when (val result = api.findRegion(code)) {
        is ApiResult.Success -> successResult(result.value.toText(), result.value.toStructuredContent())
        is ApiResult.Failure -> result.toToolResult(
            notFound = regionNotFound(code),
            notProven = "This says nothing about whether the code $code exists.",
        )
    }
}

private fun Region.toText(): String = listOfNotNull(
    name,
    "Code: $code",
    country?.let { "Country: ${it.name} (${it.code})" },
    "Source: $SOURCE",
).joinToString("\n")

private fun Region.toStructuredContent(): JsonObject = buildJsonObject {
    putRegion(this@toStructuredContent)
    put("source", SOURCE)
}
