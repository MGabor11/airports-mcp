package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.Region
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put

/** The fields that [putRegion] always writes. */
internal val requiredRegionFields = listOf("name", "code")

/** Describes what [putRegion] builds, so change the two together. */
internal fun JsonObjectBuilder.putRegionSchema() {
    putProperty("name", "string", "The region's name. \"(unassigned)\" is for airports without a region.")
    putProperty("code", "string", "The ISO 3166-2 code.")
    putPlaceSchema("country")
}

internal fun JsonObjectBuilder.putRegion(region: Region) {
    put("name", region.name)
    put("code", region.code)
    region.country?.let { putPlace("country", it) }
}
