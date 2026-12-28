package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.Airport
import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.ApiResult
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val CODE_ARGUMENT = "code"

/** Wide enough for every kind of code (BUD, LHBP, 00AK, HU-0001), and free of characters with a meaning in a URL. */
private val codePattern = Regex("[A-Za-z0-9-]{2,10}")

private val getAirportInputSchema = ToolSchema(
    properties = buildJsonObject {
        putProperty(
            CODE_ARGUMENT,
            "string",
            "The airport's IATA code, for example BUD, or its main code at $SOURCE. That is usually the ICAO code, " +
                "for example LHBP, and otherwise a code such as HU-0001.",
        )
    },
    required = listOf(CODE_ARGUMENT),
)

/** Describes what [toStructuredContent] builds, so change the two together. */
private val getAirportOutputSchema = ToolSchema(
    properties = buildJsonObject {
        putProperty("name", "string", "The airport's name.")
        putProperty("code", "string", "The main code of the airport at the source. Always present.")
        putProperty("iataCode", "string", "Left out if the airport has none, like the other codes below.")
        putProperty("icaoCode", "string", "The ICAO code.")
        putProperty("gpsCode", "string", "The code used in GPS databases.")
        putProperty("localCode", "string", "The code used within the country.")
        putProperty("type", "string", "For example large_airport, small_airport, heliport, or closed.")
        putProperty("latitude", "number", "In degrees, north is positive.")
        putProperty("longitude", "number", "In degrees, east is positive.")
        putProperty("elevationFeet", "integer", "Feet above sea level. Left out if unknown.")
        putPlaceSchema("country")
        putPlaceSchema("region")
        putProperty("source", "string", "Where the data comes from.")
    },
    required = listOf("name", "code", "type", "latitude", "longitude", "source"),
)

internal fun Server.addGetAirportTool(api: AirportsApi) {
    addTool(
        name = "get_airport",
        title = "Get airport",
        description = "Looks up one airport by its code and returns its name, codes, type, coordinates, elevation, " +
            "country and region. Use it when you know the airport's code, such as BUD or LHBP. It does not search " +
            "by name or place: use search_airports for that.",
        inputSchema = getAirportInputSchema,
        outputSchema = getAirportOutputSchema,
        // Hints for the client: the tool changes nothing, and it contacts a service outside this server.
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true),
    ) { request -> getAirport(api, request.arguments) }
}

/** Kept apart from the MCP registration, so a test can call it without a server. */
internal suspend fun getAirport(api: AirportsApi, arguments: JsonObject?): CallToolResult {
    val reader = ToolArguments(arguments)
    val code = reader.requiredText(
        CODE_ARGUMENT,
        codePattern,
        "an airport code of 2 to 10 letters, digits or hyphens, for example BUD or LHBP",
    )?.uppercase()
    // Without a code there always is an error, but the compiler can't know that.
    if (code == null) return checkNotNull(reader.error())

    return when (val result = api.findAirport(code)) {
        is ApiResult.Success -> successResult(result.value.toText(), result.value.toStructuredContent())
        is ApiResult.Failure -> result.toToolResult(
            notFound = "$SOURCE has no airport under the code $code. It finds airports by IATA code or by its own " +
                "main code, which is usually the ICAO code, so the airport may still exist under another code. City " +
                "codes such as LON do not work.",
            notProven = "This says nothing about whether the code $code exists.",
        )
    }
}

private fun Airport.toText(): String {
    val codes = listOfNotNull(
        "main $code",
        iataCode?.let { "IATA $it" },
        icaoCode?.let { "ICAO $it" },
        gpsCode?.let { "GPS $it" },
        localCode?.let { "local $it" },
    )
    return listOfNotNull(
        name,
        "Codes: ${codes.joinToString()}",
        "Type: ${if (type == "closed") "closed, no longer in use" else type.replace('_', ' ')}",
        "Coordinates: ${latitude.toPlainText()}, ${longitude.toPlainText()}",
        elevationFeet?.let { "Elevation: $it ft" },
        country?.let { "Country: ${it.name} (${it.code})" },
        region?.let { "Region: ${it.name} (${it.code})" },
        "Source: $SOURCE",
    ).joinToString("\n")
}

/** Avoids the 1.0E-4 notation that a coordinate close to zero would get. */
private fun Double.toPlainText(): String = toBigDecimal().toPlainString()

private fun Airport.toStructuredContent(): JsonObject = buildJsonObject {
    put("name", name)
    put("code", code)
    iataCode?.let { put("iataCode", it) }
    icaoCode?.let { put("icaoCode", it) }
    gpsCode?.let { put("gpsCode", it) }
    localCode?.let { put("localCode", it) }
    put("type", type)
    put("latitude", latitude)
    put("longitude", longitude)
    elevationFeet?.let { put("elevationFeet", it) }
    country?.let { putPlace("country", it) }
    region?.let { putPlace("region", it) }
    put("source", SOURCE)
}
