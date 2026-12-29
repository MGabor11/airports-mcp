package io.github.mgabor11.airportsmcp.api

import kotlinx.serialization.Serializable

@Serializable
internal data class CountryData(val attributes: CountryAttributes) {
    fun toCountry() = Country(
        code = attributes.code.toSafeText(),
        name = attributes.name.toSafeText(),
        continent = attributes.continent.toSafeText(),
    )
}

@Serializable
internal data class CountryAttributes(val name: String, val code: String, val continent: String)

@Serializable
internal data class RegionData(
    val attributes: PlaceAttributes,
    val relationships: Relationships = Relationships(),
) {
    fun toRegion(included: List<IncludedPlace>) = Region(
        code = attributes.code.toSafeText(),
        name = attributes.name.toSafeText(),
        country = included.find(relationships.country),
    )
}
