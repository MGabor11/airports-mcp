package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.Airport
import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.ApiResult
import io.github.mgabor11.airportsmcp.api.Place
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import io.modelcontextprotocol.kotlin.sdk.types.error
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

private const val CODE_ARGUMENT = "code"
private const val SOURCE = "airportsapi.com"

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
            "by name or city.",
        inputSchema = getAirportInputSchema,
        outputSchema = getAirportOutputSchema,
        // Hints for the client: the tool changes nothing, and it contacts a service outside this server.
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true),
    ) { request -> getAirport(api, request.arguments) }
}

/** Kept apart from the MCP registration, so a test can call it without a server. */
internal suspend fun getAirport(api: AirportsApi, arguments: JsonObject?): CallToolResult {
    val code = readCode(arguments)
        ?: return CallToolResult.error(
            "The \"$CODE_ARGUMENT\" argument is required and must be an airport code of 2 to 10 letters, digits or " +
                "hyphens, for example BUD or LHBP.",
        )

    return when (val result = api.findAirport(code)) {
        // CallToolResult.success() has no parameter for structured content.
        is ApiResult.Success -> CallToolResult(
            content = listOf(TextContent(result.value.toText())),
            isError = false,
            structuredContent = result.value.toStructuredContent(),
        )
        ApiResult.NotFound -> CallToolResult.error(
            "$SOURCE has no airport under the code $code. It finds airports by IATA code or by its own main code, " +
                "which is usually the ICAO code, so the airport may still exist under another code. City codes such " +
                "as LON do not work.",
        )
        ApiResult.TimedOut -> CallToolResult.error("$SOURCE took too long to answer. Try again later.")
        ApiResult.RateLimited -> CallToolResult.error(
            "$SOURCE received too many requests. Wait a minute before trying again.",
        )
        // Only a list has a cursor, so InvalidCursor can't happen here.
        ApiResult.InvalidCursor, ApiResult.Unavailable -> CallToolResult.error(
            "$SOURCE could not be reached or did not give a usable answer. This says nothing about whether the code " +
                "$code exists. Try again later.",
        )
    }
}

/** Returns the code in upper case, or null if it isn't a usable one. */
private fun readCode(arguments: JsonObject?): String? =
    (arguments?.get(CODE_ARGUMENT) as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.trim()
        // Checked before the change to upper case, which can turn other characters into letters (ß becomes SS).
        ?.takeIf { codePattern.matches(it) }
        ?.uppercase()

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

private fun JsonObjectBuilder.putPlace(key: String, place: Place) {
    putJsonObject(key) {
        put("code", place.code)
        put("name", place.name)
    }
}

private fun JsonObjectBuilder.putProperty(name: String, type: String, description: String) {
    putJsonObject(name) {
        put("type", type)
        put("description", description)
    }
}

private fun JsonObjectBuilder.putPlaceSchema(name: String) {
    putJsonObject(name) {
        put("type", "object")
        put("description", "The $name's code and name. Left out if unknown.")
        putJsonObject("properties") {
            putProperty("code", "string", "The ISO code.")
            putProperty("name", "string", "The name.")
        }
    }
}
