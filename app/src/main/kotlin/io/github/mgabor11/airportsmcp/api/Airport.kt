package io.github.mgabor11.airportsmcp.api

/** An airport as the rest of the program sees it, free of the API's JSON structure. */
internal data class Airport(
    /** The code airportsapi.com files the airport under. Every airport has one, unlike the codes below. */
    val code: String,
    val name: String,
    /** For example `large_airport`, `heliport` or `closed`. */
    val type: String,
    val latitude: Double,
    val longitude: Double,
    val elevationFeet: Int?,
    val iataCode: String?,
    val icaoCode: String?,
    val gpsCode: String?,
    val localCode: String?,
    val country: Place?,
    val region: Place?,
)

/** A country or a region. */
internal data class Place(val code: String, val name: String)

/** Every way a lookup can end. The compiler makes the caller handle each one, which an exception would not. */
internal sealed interface AirportLookup {
    data class Found(val airport: Airport) : AirportLookup

    data object NotFound : AirportLookup

    data object TimedOut : AirportLookup

    data object RateLimited : AirportLookup

    /** The API couldn't be reached, reported an error, or sent something that isn't an airport. */
    data object Unavailable : AirportLookup
}
