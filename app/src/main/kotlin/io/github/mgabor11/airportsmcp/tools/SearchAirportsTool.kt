package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.Airport
import io.github.mgabor11.airportsmcp.api.AirportFilter
import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.ApiResult
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val NAME_ARGUMENT = "name"
private const val MAIN_CODE_ARGUMENT = "mainCode"
private const val TYPE_ARGUMENT = "type"
private const val COUNTRY_ARGUMENT = "country"
private const val REGION_ARGUMENT = "region"

private val airportTypes = listOf(
    "large_airport",
    "medium_airport",
    "small_airport",
    "heliport",
    "seaplane_base",
    "balloonport",
    "closed",
)

private val namePattern = Regex("[^,\\p{Cntrl}]{2,100}")
private val mainCodePattern = Regex("[A-Za-z0-9-]{2,10}")
private val countryPattern = Regex("[A-Za-z]{2}")

/** Mostly like HU-BU, but the API also has codes such as GB-U-A for airports without a known region. */
private val regionPattern = Regex("[A-Za-z]{2}-[A-Za-z0-9-]{1,10}")

private val searchAirportsInputSchema = ToolSchema(
    properties = buildJsonObject {
        putProperty(
            NAME_ARGUMENT,
            "string",
            "A part of the airport's name, for example Heathrow. Write accents as in the official name: Málaga, not " +
                "Malaga. No commas.",
        )
        putProperty(
            MAIN_CODE_ARGUMENT,
            "string",
            "A part of the main code at $SOURCE, which is usually the ICAO code, for example LHB. It does not match " +
                "IATA codes: BUD finds YBUD in Australia, not Budapest.",
        )
        putChoice(TYPE_ARGUMENT, airportTypes, "The type of airport. Without it, closed airports are included too.")
        putProperty(
            COUNTRY_ARGUMENT,
            "string",
            "The country's ISO 3166-1 code of two letters, for example HU for Hungary or GB for the United Kingdom.",
        )
        putProperty(REGION_ARGUMENT, "string", "The region's ISO 3166-2 code, for example HU-BU for Budapest.")
        putPageArguments()
    },
)

/** Describes the fields that [airportList] writes, so change the two together. */
private val searchAirportsOutputSchema = ToolSchema(
    properties = buildJsonObject {
        putPageSchema("airports", requiredFields = listOf("name", "code", "type")) {
            putProperty("name", "string", "The airport's name.")
            putProperty("code", "string", "The main code of the airport at the source. get_airport accepts it.")
            putProperty("iataCode", "string", "Left out if the airport has none.")
            putProperty("type", "string", "For example large_airport, small_airport, heliport, or closed.")
            putPlaceSchema("country")
            putPlaceSchema("region")
        }
    },
    required = listOf("airports", "source"),
)

/** Only what tells the airports apart. get_airport has the rest. */
private val airportList = ListFormat<Airport>(
    singular = "airport",
    plural = "airports",
    toLine = { airport ->
        listOfNotNull(
            airport.name,
            listOfNotNull("main ${airport.code}", airport.iataCode?.let { "IATA $it" }).joinToString(),
            airport.type.replace('_', ' '),
            listOfNotNull(airport.region, airport.country)
                .joinToString { "${it.name} (${it.code})" }
                .ifEmpty { null },
        ).joinToString(" | ")
    },
    putFields = { airport ->
        put("name", airport.name)
        put("code", airport.code)
        airport.iataCode?.let { put("iataCode", it) }
        put("type", airport.type)
        airport.country?.let { putPlace("country", it) }
        airport.region?.let { putPlace("region", it) }
    },
)

internal fun Server.addSearchAirportsTool(api: AirportsApi) {
    addTool(
        name = "search_airports",
        title = "Search airports",
        description = "Lists the airports that match all given filters: a part of the name, a part of the main code, " +
            "type, country, or region. At least one filter is required. Use it for questions such as which large " +
            "airports are in Hungary, or to find an airport by name when you don't know its code. If you know the " +
            "IATA or ICAO code, use get_airport, which also returns the coordinates and elevation. A long list comes " +
            "in pages.",
        inputSchema = searchAirportsInputSchema,
        outputSchema = searchAirportsOutputSchema,
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true),
    ) { request -> searchAirports(api, request.arguments) }
}

/** Kept apart from the MCP registration, so a test can call it without a server. */
internal suspend fun searchAirports(api: AirportsApi, arguments: JsonObject?): CallToolResult {
    val reader = ToolArguments(arguments)
    val filter = reader.readFilter()
    val page = reader.page()
    reader.error()?.let { return it }

    return when (val result = api.searchAirports(filter, page)) {
        is ApiResult.Success -> result.value.toToolResult(airportList, page, noMatches = filter.explainNoMatches())
        is ApiResult.Failure -> result.toToolResult(
            notFound = filter.explainNotFound(),
            notProven = airportList.notProven(page),
        )
    }
}

private fun ToolArguments.readFilter(): AirportFilter {
    val filter = AirportFilter(
        name = optionalText(
            NAME_ARGUMENT,
            namePattern,
            "2 to 100 characters without a comma, because $SOURCE reads a comma as \"or\"",
        ),
        mainCode = optionalText(MAIN_CODE_ARGUMENT, mainCodePattern, "2 to 10 letters, digits or hyphens")?.uppercase(),
        type = optionalChoice(TYPE_ARGUMENT, airportTypes),
        // The API only knows these two in upper case.
        country = optionalText(COUNTRY_ARGUMENT, countryPattern, "an ISO code of two letters, for example HU")
            ?.uppercase(),
        region = optionalText(REGION_ARGUMENT, regionPattern, "an ISO 3166-2 code, for example HU-BU")?.uppercase(),
    )
    // Without a filter, the list would be every airport in the world.
    check(filter != AirportFilter()) {
        "At least one of these arguments is required: $NAME_ARGUMENT, $MAIN_CODE_ARGUMENT, $TYPE_ARGUMENT, " +
            "$COUNTRY_ARGUMENT, $REGION_ARGUMENT."
    }
    // The search only uses the region, so a country that doesn't fit would be ignored without a word.
    check(filter.country == null || filter.region == null || filter.region.startsWith("${filter.country}-")) {
        "The region ${filter.region} is not in the country ${filter.country}. Correct one of them or leave it out."
    }
    return filter
}

private fun AirportFilter.explainNoMatches(): String = listOfNotNull(
    "No airport matches all of these filters.",
    name?.let { "The name must be a part of the official name, with its accents: Málaga, not Malaga." },
    mainCode?.let { "The main code is not the IATA code. For an IATA code, use get_airport." },
).joinToString(" ")

/** Only the path can lead to nothing, and the filters in the path are the region or else the country. */
private fun AirportFilter.explainNotFound(): String = when {
    region != null -> "$SOURCE has no region under the code $region. It uses ISO 3166-2 codes, for example HU-BU."
    country != null -> "$SOURCE has no country under the code $country. It uses ISO 3166-1 codes of two letters, " +
        "for example HU, or GB for the United Kingdom."
    else -> "$SOURCE did not find its list of airports. This does not mean that there are no such airports."
}
