package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.Airport
import io.github.mgabor11.airportsmcp.api.AirportsApi
import io.github.mgabor11.airportsmcp.api.ApiResult
import io.github.mgabor11.airportsmcp.api.Coordinates
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import io.modelcontextprotocol.kotlin.sdk.types.error
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.math.RoundingMode

private const val FROM_ARGUMENT = "from"
private const val TO_ARGUMENT = "to"

/** Also in the structured content, because some clients show the model only that. */
private const val STRAIGHT_LINE_NOTE =
    "This is the straight-line (great-circle) distance over the earth's surface, not the length of a flight route."

private val airportDistanceInputSchema = ToolSchema(
    properties = buildJsonObject {
        putProperty(
            FROM_ARGUMENT,
            "string",
            "The first airport's IATA code, for example BUD, or its main code at $SOURCE, which is usually the ICAO " +
                "code, for example LHBP.",
        )
        putProperty(TO_ARGUMENT, "string", "The second airport's code, of the same kinds.")
    },
    required = listOf(FROM_ARGUMENT, TO_ARGUMENT),
)

/** Describes what [distanceResult] builds, so change the two together. */
private val airportDistanceOutputSchema = ToolSchema(
    properties = buildJsonObject {
        putEndpointSchema("from", "The first airport.")
        putEndpointSchema("to", "The second airport.")
        putProperty("distanceKilometres", "number", "The straight-line distance in kilometres.")
        putProperty("distanceNauticalMiles", "number", "The same distance in nautical miles.")
        putProperty("note", "string", "What kind of distance this is.")
        putProperty("source", "string", "Where the coordinates come from.")
    },
    required = listOf("from", "to", "distanceKilometres", "distanceNauticalMiles", "note", "source"),
)

internal fun Server.addAirportDistanceTool(api: AirportsApi) {
    addTool(
        name = "airport_distance",
        title = "Airport distance",
        description = "Calculates how far apart two airports are, as the straight-line (great-circle) distance in " +
            "kilometres and nautical miles. Use it for every question about the distance between two airports, " +
            "instead of calculating it from coordinates. It needs the code of both airports, such as BUD and LHR: " +
            "if you only know a name, use search_airports first. It does not give flight routes or flight times.",
        inputSchema = airportDistanceInputSchema,
        outputSchema = airportDistanceOutputSchema,
        toolAnnotations = ToolAnnotations(readOnlyHint = true, openWorldHint = true),
    ) { request -> airportDistance(api, request.arguments) }
}

/** Kept apart from the MCP registration, so a test can call it without a server. */
internal suspend fun airportDistance(api: AirportsApi, arguments: JsonObject?): CallToolResult {
    val reader = ToolArguments(arguments)
    val fromCode = reader.requiredAirport(FROM_ARGUMENT)
    val toCode = reader.requiredAirport(TO_ARGUMENT)
    // Without both codes there always is an error, but the compiler can't know that.
    if (fromCode == null || toCode == null) return checkNotNull(reader.error())

    // At the same time, so the model waits for the slower answer and not for the sum of the two.
    val (from, to) = coroutineScope {
        val from = async { api.findAirport(fromCode) }
        val to = async { api.findAirport(toCode) }
        from.await() to to.await()
    }

    // Both are checked before giving up, so the model can correct both codes at once.
    val problems = mutableListOf<String>()
    val fromPlace = from.locate(fromCode, problems)
    val toPlace = to.locate(toCode, problems)
    return if (fromPlace == null || toPlace == null) {
        // The same problem twice, such as a timeout, is only worth telling once.
        CallToolResult.error(problems.distinct().joinToString("\n"))
    } else {
        distanceResult(fromPlace, toPlace)
    }
}

/** An airport that certainly has coordinates. */
private class LocatedAirport(val airport: Airport, val coordinates: Coordinates)

/** Returns null and adds to the [problems] if there is no airport under the [code], or if it has no coordinates. */
private fun ApiResult<Airport>.locate(code: String, problems: MutableList<String>): LocatedAirport? {
    when (this) {
        is ApiResult.Failure -> problems += explainAirport(code)
        is ApiResult.Success -> {
            value.coordinates?.let { return LocatedAirport(value, it) }
            problems += "$SOURCE has no coordinates for the airport $code, so the distance can't be calculated."
        }
    }
    return null
}

private fun distanceResult(from: LocatedAirport, to: LocatedAirport): CallToolResult {
    val exactKilometres = greatCircleKilometres(from.coordinates, to.coordinates)
    val kilometres = exactKilometres.toOneDecimal()
    val nauticalMiles = kilometresToNauticalMiles(exactKilometres).toOneDecimal()
    return successResult(
        lines = listOf(
            "${from.airport.label()} to ${to.airport.label()}: $kilometres km ($nauticalMiles nautical miles)",
            STRAIGHT_LINE_NOTE,
            "Source of the coordinates: $SOURCE",
        ),
        structuredContent = buildJsonObject {
            putEndpoint("from", from.airport)
            putEndpoint("to", to.airport)
            put("distanceKilometres", kilometres)
            put("distanceNauticalMiles", nauticalMiles)
            put("note", STRAIGHT_LINE_NOTE)
            put("source", SOURCE)
        },
    )
}

private fun Airport.label(): String = "$name ($code)"

private fun Double.toOneDecimal(): Double = toBigDecimal().setScale(1, RoundingMode.HALF_UP).toDouble()

/** Describes what [putEndpoint] builds. */
private fun JsonObjectBuilder.putEndpointSchema(name: String, description: String) {
    putJsonObject(name) {
        put("type", "object")
        put("description", description)
        putJsonObject("properties") {
            putProperty("name", "string", "The airport's name.")
            putProperty("code", "string", "The main code of the airport at the source.")
            putProperty("iataCode", "string", "Left out if the airport has none.")
        }
        putJsonArray("required") { listOf("name", "code").forEach { add(JsonPrimitive(it)) } }
    }
}

private fun JsonObjectBuilder.putEndpoint(key: String, airport: Airport) {
    putJsonObject(key) {
        put("name", airport.name)
        put("code", airport.code)
        airport.iataCode?.let { put("iataCode", it) }
    }
}
