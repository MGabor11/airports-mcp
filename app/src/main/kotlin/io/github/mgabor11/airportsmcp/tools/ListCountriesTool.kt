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

private const val CONTINENT_ARGUMENT = "continent"

private val listCountriesInputSchema = ToolSchema(
    properties = buildJsonObject {
        putProperty(
            NAME_ARGUMENT,
            "string",
            "A part of the country's name in English, for example Turkey. Other spellings, such as Türkiye, find " +
                "nothing. No commas.",
        )
        putChoice(CONTINENT_ARGUMENT, continents.keys.toList(), "The continent's code: $continentLegend.")
        putPageArguments()
    },
)

private val listCountriesOutputSchema = ToolSchema(
    properties = buildJsonObject {
        putPageSchema("countries", requiredFields = countryFields) { putCountrySchema() }
    },
    required = listOf("countries", "source"),
)

private val countryList = ListFormat<Country>(
    singular = "country",
    plural = "countries",
    toLine = { country -> "${country.name} | ${country.code} | ${country.continentText()}" },
    putFields = { country -> putCountry(country) },
)

internal fun Server.addListCountriesTool(api: AirportsApi) {
    addTool(
        name = "list_countries",
        title = "List countries",
        description = "Lists countries with their ISO code and continent, all of them or only those that match a " +
            "part of the name or a continent. Use it to find the code of a country, which other tools need, or to " +
            "see the countries of a continent. If you already have the code, use get_country. A long list comes in " +
            "pages.",
        inputSchema = listCountriesInputSchema,
        outputSchema = listCountriesOutputSchema,
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true),
    ) { request -> listCountries(api, request.arguments) }
}

/** Kept apart from the MCP registration, so a test can call it without a server. */
internal suspend fun listCountries(api: AirportsApi, arguments: JsonObject?): CallToolResult {
    val reader = ToolArguments(arguments)
    val name = reader.name()
    val continent = reader.optionalChoice(CONTINENT_ARGUMENT, continents.keys.toList())
    val page = reader.page()
    reader.error()?.let { return it }

    return when (val result = api.listCountries(name, continent, page)) {
        is ApiResult.Success -> result.value.toToolResult(countryList, page, noMatches = explainNoMatches(name))
        is ApiResult.Failure -> result.toToolResult(
            notFound = listNotFound(countryList),
            notProven = countryList.notProven(page),
        )
    }
}

private fun explainNoMatches(name: String?): String = listOfNotNull(
    "No country matches all of these filters.",
    name?.let { "Each country has only one name here, in English: Turkey, not Türkiye." },
    accentHint(name),
).joinToString(" ")
