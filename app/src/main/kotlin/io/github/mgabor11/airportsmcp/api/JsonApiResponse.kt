package io.github.mgabor11.airportsmcp.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The JSON:API document for one item. The places it refers to arrive in [included], next to the item. */
@Serializable
internal data class ItemResponse<T>(
    val data: T,
    val included: List<IncludedPlace> = emptyList(),
)

/** The JSON:API document for one page of a list. All items share [included], where each place appears once. */
@Serializable
internal data class PageResponse<T>(
    val data: List<T>,
    val meta: PageMeta,
    val included: List<IncludedPlace> = emptyList(),
)

@Serializable
internal data class PageMeta(
    @SerialName("next_cursor") val nextCursor: String? = null,
    @SerialName("prev_cursor") val previousCursor: String? = null,
)

@Serializable
internal data class IncludedPlace(val id: String, val type: String, val attributes: PlaceAttributes)

@Serializable
internal data class PlaceAttributes(val name: String, val code: String)

/** Links an item to the places in `included`. */
@Serializable
internal data class Relationships(val country: Relationship? = null, val region: Relationship? = null)

@Serializable
internal data class Relationship(val data: ResourceId? = null)

/** An id is only unique within its type. */
@Serializable
internal data class ResourceId(val type: String, val id: String)

/** Finds the place that [relationship] points to, or null if there is none. */
internal fun List<IncludedPlace>.find(relationship: Relationship?): Place? {
    val target = relationship?.data ?: return null
    return firstOrNull { it.type == target.type && it.id == target.id }
        ?.let { Place(code = it.attributes.code.toSafeText(), name = it.attributes.name.toSafeText()) }
}
