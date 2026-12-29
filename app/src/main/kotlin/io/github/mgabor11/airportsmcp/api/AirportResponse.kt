package io.github.mgabor11.airportsmcp.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class AirportData(
    val attributes: AirportAttributes,
    val relationships: Relationships = Relationships(),
) {
    fun toAirport(included: List<IncludedPlace>) = Airport(
        code = attributes.code.toSafeText(),
        name = attributes.name.toSafeText(),
        type = attributes.type.toSafeText(),
        coordinates = attributes.toCoordinates(),
        elevationFeet = attributes.elevation,
        iataCode = attributes.iataCode?.toSafeText(),
        icaoCode = attributes.icaoCode?.toSafeText(),
        gpsCode = attributes.gpsCode?.toSafeText(),
        localCode = attributes.localCode?.toSafeText(),
        country = included.find(relationships.country),
        region = included.find(relationships.region),
    )
}

@Serializable
internal data class AirportAttributes(
    val name: String,
    val code: String,
    val type: String,
    // Without a default, so null means unknown, but a missing field still counts as an answer we can't read.
    val latitude: Double?,
    val longitude: Double?,
    val elevation: Int? = null,
    @SerialName("iata_code") val iataCode: String? = null,
    @SerialName("icao_code") val icaoCode: String? = null,
    @SerialName("gps_code") val gpsCode: String? = null,
    @SerialName("local_code") val localCode: String? = null,
) {
    fun toCoordinates(): Coordinates? =
        if (latitude == null || longitude == null) null else Coordinates(latitude, longitude)
}
