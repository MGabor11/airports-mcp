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

private val listRegionsInputSchema = ToolSchema(
    properties = buildJsonObject {
        putProperty(
            COUNTRY_ARGUMENT,
            "string",
            "The country's ISO 3166-1 code of two letters, for example HU for Hungary or GB for the United Kingdom.",
        )
        putProperty(
            NAME_ARGUMENT,
            "string",
            "A part of the region's name, usually in English, for example Bavaria. Other spellings, such as Bayern, " +
                "find nothing. No commas.",
        )
        putPageArguments()
    },
)

private val listRegionsOutputSchema = ToolSchema(
    properties = buildJsonObject {
        putPageSchema("regions", requiredFields = requiredRegionFields) { putRegionSchema() }
    },
    required = listOf("regions", "source"),
)

private val regionList = ListFormat<Region>(
    singular = "region",
    plural = "regions",
    toLine = { region ->
        listOfNotNull(region.name, region.code, region.country?.let { "${it.name} (${it.code})" }).joinToString(" | ")
    },
    putFields = { region -> putRegion(region) },
)

internal fun Server.addListRegionsTool(api: AirportsApi) {
    addTool(
        name = "list_regions",
        title = "List regions",
        description = "Lists the regions of a country, such as its states, provinces or counties, or finds regions " +
            "by a part of their name. It needs a country, a name, or both. Use it to find the code of a region, " +
            "which search_airports needs, or to see how a country is divided. If you already have the code, use " +
            "get_region. A long list comes in pages.",
        inputSchema = listRegionsInputSchema,
        outputSchema = listRegionsOutputSchema,
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true),
    ) { request -> listRegions(api, request.arguments) }
}

/** Kept apart from the MCP registration, so a test can call it without a server. */
internal suspend fun listRegions(api: AirportsApi, arguments: JsonObject?): CallToolResult {
    val reader = ToolArguments(arguments)
    val country = reader.optionalCountry(COUNTRY_ARGUMENT)
    val name = reader.name()
    val page = reader.page()
    // Without either, the list would be the thousands of regions of the whole world.
    reader.check(country != null || name != null) {
        "At least one of these arguments is required: $COUNTRY_ARGUMENT, $NAME_ARGUMENT."
    }
    reader.error()?.let { return it }

    return when (val result = api.listRegions(country, name, page)) {
        is ApiResult.Success -> result.value.toToolResult(regionList, page, noMatches = explainNoMatches(name))
        is ApiResult.Failure -> result.toToolResult(
            notFound = country?.let { countryNotFound(it) } ?: listNotFound(regionList),
            notProven = regionList.notProven(page),
        )
    }
}

private fun explainNoMatches(name: String?): String = listOfNotNull(
    "No region matches all of these filters.",
    name?.let { "Each region has only one name here, usually in English: Bavaria, not Bayern." },
    accentHint(name),
).joinToString(" ")
