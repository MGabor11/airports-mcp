package io.github.mgabor11.airportsmcp.tools

import io.github.mgabor11.airportsmcp.api.Coordinates
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The mean radius. The earth is slightly flat, so the distance can be about 0.5% off. */
private const val EARTH_RADIUS_KILOMETRES = 6371.0088

/** Exact by definition. */
private const val KILOMETRES_PER_NAUTICAL_MILE = 1.852

/** The shortest way over the earth's surface, by the haversine formula. It stays accurate for places close together. */
internal fun greatCircleKilometres(from: Coordinates, to: Coordinates): Double {
    val fromLatitude = Math.toRadians(from.latitude)
    val toLatitude = Math.toRadians(to.latitude)
    val longitudeDifference = Math.toRadians(to.longitude - from.longitude)

    val haversine = haversine(toLatitude - fromLatitude) +
        cos(fromLatitude) * cos(toLatitude) * haversine(longitudeDifference)
    // For opposite sides of the earth, rounding can give slightly more than 1, and asin would turn that into NaN.
    return 2 * EARTH_RADIUS_KILOMETRES * asin(sqrt(haversine.coerceAtMost(1.0)))
}

internal fun kilometresToNauticalMiles(kilometres: Double): Double = kilometres / KILOMETRES_PER_NAUTICAL_MILE

private fun haversine(angle: Double): Double = sin(angle / 2).pow(2)
