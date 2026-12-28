package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.Country
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

/** The continents by the code the API uses. The names are ours: the API only sends the codes. */
internal val continents = mapOf(
    "AF" to "Africa",
    "AN" to "Antarctica",
    "AS" to "Asia",
    "EU" to "Europe",
    "NA" to "North America",
    "OC" to "Oceania",
    "SA" to "South America",
)

/** For example "AF is Africa, AN is Antarctica", so that the model doesn't have to guess what a code means. */
internal val continentLegend = continents.entries.joinToString { (code, name) -> "$code is $name" }

internal val countryFields = listOf("name", "code", "continent")

/** Describes what [putCountry] builds, so change the two together. All of [countryFields] are always present. */
internal fun JsonObjectBuilder.putCountrySchema() {
    putProperty("name", "string", "The country's name in English.")
    putProperty("code", "string", "The ISO 3166-1 code of two letters.")
    putProperty("continent", "string", "The continent's code: $continentLegend.")
}

internal fun JsonObjectBuilder.putCountry(country: Country) {
    put("name", country.name)
    put("code", country.code)
    put("continent", country.continent)
}

/** The continent's name and code, or only the code if we don't know it. */
internal fun Country.continentText(): String = continents[continent]?.let { "$it ($continent)" } ?: continent
