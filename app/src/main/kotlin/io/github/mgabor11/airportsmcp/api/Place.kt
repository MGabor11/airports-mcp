package io.github.mgabor11.airportsmcp.api

/** A country or a region, as far as something that lies in it needs to know. */
internal data class Place(val code: String, val name: String)

internal data class Country(
    /** The ISO 3166-1 code, for example `HU`. */
    val code: String,
    val name: String,
    /** A code of two letters, for example `EU`. */
    val continent: String,
)

internal data class Region(
    /** Starts with the country's code, for example `HU-BU`. */
    val code: String,
    val name: String,
    val country: Place?,
)
