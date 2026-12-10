package com.keiranhaas.threedradarcamera.alerts

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

class Warning(
    val event: String,
    val headline: String,
    val expiresMillis: Long,
    val rings: List<DoubleArray>
)

class WarningProximity(
    val warning: Warning,
    val inside: Boolean,
    val distanceMeters: Float,
    val bearingDegrees: Float
)

object WarningGeometry {

    const val NEAR_METERS = 100_000f

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun severity(event: String): Int = when (event) {
        "Tornado Warning" -> 3
        "Severe Thunderstorm Warning" -> 2
        "Flash Flood Warning" -> 1
        else -> 0
    }

    fun evaluate(warning: Warning, userLatitude: Double, userLongitude: Double): WarningProximity {
        val metersPerDegreeNorth = Math.toRadians(1.0) * EARTH_RADIUS_METERS
        val metersPerDegreeEast = metersPerDegreeNorth * cos(Math.toRadians(userLatitude))

        var crossings = 0
        var bestDistance = Double.MAX_VALUE
        var bestEast = 0.0
        var bestNorth = 0.0

        for (ring in warning.rings) {
            val pointCount = ring.size / 2
            if (pointCount < 3) continue

            for (i in 0 until pointCount) {
                val j = (i + 1) % pointCount
                val x1 = (ring[i * 2] - userLongitude) * metersPerDegreeEast
                val y1 = (ring[i * 2 + 1] - userLatitude) * metersPerDegreeNorth
                val x2 = (ring[j * 2] - userLongitude) * metersPerDegreeEast
                val y2 = (ring[j * 2 + 1] - userLatitude) * metersPerDegreeNorth

                if ((y1 > 0.0) != (y2 > 0.0)) {
                    val crossX = x1 + (0.0 - y1) * (x2 - x1) / (y2 - y1)
                    if (crossX > 0.0) crossings++
                }

                val dx = x2 - x1
                val dy = y2 - y1
                val lengthSquared = dx * dx + dy * dy
                val t = if (lengthSquared == 0.0) {
                    0.0
                } else {
                    (-(x1 * dx + y1 * dy) / lengthSquared).coerceIn(0.0, 1.0)
                }
                val px = x1 + t * dx
                val py = y1 + t * dy
                val distance = hypot(px, py)
                if (distance < bestDistance) {
                    bestDistance = distance
                    bestEast = px
                    bestNorth = py
                }
            }
        }

        if (bestDistance == Double.MAX_VALUE) {
            return WarningProximity(warning, false, Float.MAX_VALUE, Float.NaN)
        }

        val inside = crossings % 2 == 1
        if (inside) return WarningProximity(warning, true, 0f, Float.NaN)

        val bearing = ((Math.toDegrees(atan2(bestEast, bestNorth)) + 360.0) % 360.0).toFloat()
        return WarningProximity(warning, false, bestDistance.toFloat(), bearing)
    }

    fun mostRelevant(
        warnings: List<Warning>,
        userLatitude: Double,
        userLongitude: Double,
        nowMillis: Long,
        maximumDistanceMeters: Float = NEAR_METERS
    ): WarningProximity? {
        var bestInside: WarningProximity? = null
        var bestNear: WarningProximity? = null

        for (warning in warnings) {
            if (warning.expiresMillis in 1 until nowMillis) continue
            val proximity = evaluate(warning, userLatitude, userLongitude)

            if (proximity.inside) {
                val current = bestInside
                if (current == null ||
                    severity(warning.event) > severity(current.warning.event)
                ) {
                    bestInside = proximity
                }
            } else if (proximity.distanceMeters <= maximumDistanceMeters) {
                val current = bestNear
                if (current == null || proximity.distanceMeters < current.distanceMeters) {
                    bestNear = proximity
                }
            }
        }
        return bestInside ?: bestNear
    }
}