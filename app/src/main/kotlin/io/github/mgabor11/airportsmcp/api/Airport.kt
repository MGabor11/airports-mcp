package io.github.mgabor11.airportsmcp.api

/** An airport as the rest of the program sees it, free of the API's JSON structure. */
internal data class Airport(
    /** The code airportsapi.com files the airport under. Every airport has one, unlike the codes below. */
    val code: String,
    val name: String,
    /** For example `large_airport`, `heliport` or `closed`. */
    val type: String,
    /** Null if the API doesn't know where the airport is. */
    val coordinates: Coordinates?,
    val elevationFeet: Int?,
    val iataCode: String?,
    val icaoCode: String?,
    val gpsCode: String?,
    val localCode: String?,
    val country: Place?,
    val region: Place?,
)

/** A place on the map, in degrees. One class for both numbers, so that nobody can have only half a position. */
internal data class Coordinates(
    /** North is positive. */
    val latitude: Double,
    /** East is positive. */
    val longitude: Double,
)

/** What to search airports by. An airport has to match everything that isn't null. */
internal data class AirportFilter(
    /**
     * Any part of the name. The API ignores upper and lower case, but not accents, and reads a comma as "or". It never
     * finds a capital letter with an accent: only "rebro" finds Örebro.
     */
    val name: String? = null,
    /** Any part of [Airport.code]. The API doesn't look at the other codes. */
    val mainCode: String? = null,
    val type: String? = null,
    /** In upper case, like [region]. */
    val country: String? = null,
    /** Takes the place of [country], because a region lies in only one country. */
    val region: String? = null,
)
