package io.github.mgabor11.airportsmcp.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The JSON:API document for one airport. The country and region arrive in [included], next to the airport. */
@Serializable
internal data class AirportResponse(
    val data: AirportData,
    val included: List<IncludedPlace> = emptyList(),
) {
    fun toAirport() = Airport(
        code = data.attributes.code,
        name = data.attributes.name,
        type = data.attributes.type,
        latitude = data.attributes.latitude,
        longitude = data.attributes.longitude,
        elevationFeet = data.attributes.elevation,
        iataCode = data.attributes.iataCode,
        icaoCode = data.attributes.icaoCode,
        gpsCode = data.attributes.gpsCode,
        localCode = data.attributes.localCode,
        country = includedPlace("countries"),
        region = includedPlace("regions"),
    )

    private fun includedPlace(type: String): Place? =
        included.firstOrNull { it.type == type }?.attributes?.let { Place(code = it.code, name = it.name) }
}

@Serializable
internal data class AirportData(val attributes: AirportAttributes)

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

@Serializable
internal data class IncludedPlace(val type: String, val attributes: PlaceAttributes)

@Serializable
internal data class PlaceAttributes(val name: String, val code: String)
