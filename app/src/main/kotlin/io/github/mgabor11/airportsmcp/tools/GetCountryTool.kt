package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.ApiResult
import io.github.mgabor11.airportsmcp.api.Country
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val getCountryInputSchema = ToolSchema(
    properties = buildJsonObject {
        putProperty(
            CODE_ARGUMENT,
            "string",
            "The country's ISO 3166-1 code of two letters, for example HU for Hungary or GB for the United Kingdom.",
        )
    },
    required = listOf(CODE_ARGUMENT),
)

private val getCountryOutputSchema = ToolSchema(
    properties = buildJsonObject {
        putCountrySchema()
        putProperty("source", "string", "Where the data comes from.")
    },
    required = countryFields + "source",
)

internal fun Server.addGetCountryTool(api: AirportsApi) {
    addTool(
        name = "get_country",
        title = "Get country",
        description = "Looks up one country by its ISO code of two letters and returns its name and continent. Use " +
            "it when you have a code and need to know which country it is. To find a code by the country's name, use " +
            "list_countries. For the airports in a country, use search_airports.",
        inputSchema = getCountryInputSchema,
        outputSchema = getCountryOutputSchema,
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true),
    ) { request -> getCountry(api, request.arguments) }
}

/** Kept apart from the MCP registration, so a test can call it without a server. */
internal suspend fun getCountry(api: AirportsApi, arguments: JsonObject?): CallToolResult {
    val reader = ToolArguments(arguments)
    // Without a code there always is an error, but the compiler can't know that.
    val code = reader.requiredCountry(CODE_ARGUMENT) ?: return checkNotNull(reader.error())

    return when (val result = api.findCountry(code)) {
        is ApiResult.Success -> successResult(result.value.toText(), result.value.toStructuredContent())
        is ApiResult.Failure -> result.toToolResult(
            notFound = countryNotFound(code),
            notProven = "This says nothing about whether the code $code exists.",
        )
    }
}

private fun Country.toText(): String = listOf(
    name,
    "Code: $code",
    "Continent: ${continentText()}",
    "Source: $SOURCE",
).joinToString("\n")

private fun Country.toStructuredContent(): JsonObject = buildJsonObject {
    putCountry(this@toStructuredContent)
    put("source", SOURCE)
}
