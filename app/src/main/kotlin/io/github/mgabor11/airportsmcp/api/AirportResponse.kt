package io.github.mgabor11.airportsmcp.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class AirportData(
    val attributes: AirportAttributes,
    val relationships: Relationships = Relationships(),
) {
    fun toAirport(included: List<IncludedPlace>) = Airport(
        code = attributes.code,
        name = attributes.name,
        type = attributes.type,
        latitude = attributes.latitude,
        longitude = attributes.longitude,
        elevationFeet = attributes.elevation,
        iataCode = attributes.iataCode,
        icaoCode = attributes.icaoCode,
        gpsCode = attributes.gpsCode,
        localCode = attributes.localCode,
        country = included.find(relationships.country),
        region = included.find(relationships.region),
    )
}

@Serializable
internal data class AirportAttributes(
    val name: String,
    val code: String,
    val type: String,
    val latitude: Double,
    val longitude: Double,
    val elevation: Int? = null,
    @SerialName("iata_code") val iataCode: String? = null,
    @SerialName("icao_code") val icaoCode: String? = null,
    @SerialName("gps_code") val gpsCode: String? = null,
    @SerialName("local_code") val localCode: String? = null,
)
