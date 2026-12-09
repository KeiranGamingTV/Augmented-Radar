package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarVolume
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

class StormIndex(
    val radarLatitude: Double,
    val radarLongitude: Double,
    val isSynthetic: Boolean,
    val eastMeters: FloatArray,
    val northMeters: FloatArray,
    val dbz: FloatArray
) {
    val size: Int
        get() = dbz.size
}

class TargetFix(
    val distanceMeters: Float,
    val bearingDegrees: Float,
    val dbz: Float = Float.NaN
)

object StormLocator {

    const val STORM_DBZ = 30f

    private const val CELL_METERS = 500.0
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    private val points = arrayOf(
        "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
        "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
    )

    fun build(volume: RadarVolume, thresholdDbz: Float = STORM_DBZ): StormIndex {
        val frame = RadarGeometry.SiteFrame(volume.radarLatitude, volume.feedhornHeightMeters)
        val scratch = FloatArray(3)
        val slots = HashMap<Long, Int>()
        var east = FloatArray(4096)
        var north = FloatArray(4096)
        var peak = FloatArray(4096)
        var count = 0

        for (sweep in volume.sweeps) {
            for (radial in 0 until sweep.radialCount) {
                val azimuth = sweep.azimuthDegrees[radial].toDouble()
                val elevation = sweep.radialElevationDegrees[radial].toDouble()
                for (gate in 0 until sweep.gateCount) {
                    val dbz = sweep.dbzAt(radial, gate)
                    if (dbz.isNaN() || dbz < thresholdDbz) continue

                    frame.toScene(
                        sweep.gateCenterRangeMeters(gate).toDouble(),
                        azimuth,
                        elevation,
                        scratch,
                        0
                    )
                    val e = scratch[0]
                    val n = -scratch[2]

                    val key =
                        (floor(e / CELL_METERS).toLong() shl 32) xor
                                (floor(n / CELL_METERS).toLong() and 0xFFFFFFFFL)

                    val existing = slots[key]
                    if (existing != null) {
                        if (dbz > peak[existing]) peak[existing] = dbz
                        continue
                    }

                    if (count == east.size) {
                        east = east.copyOf(count * 2)
                        north = north.copyOf(count * 2)
                        peak = peak.copyOf(count * 2)
                    }
                    east[count] = e
                    north[count] = n
                    peak[count] = dbz
                    slots[key] = count
                    count++
                }
            }
        }

        return StormIndex(
            radarLatitude = volume.radarLatitude,
            radarLongitude = volume.radarLongitude,
            isSynthetic = volume.isSynthetic,
            eastMeters = east.copyOf(count),
            northMeters = north.copyOf(count),
            dbz = peak.copyOf(count)
        )
    }

    fun nearestStorm(
        index: StormIndex,
        userLatitude: Double,
        userLongitude: Double
    ): TargetFix? {
        if (index.size == 0) return null

        val userNorth = Math.toRadians(userLatitude - index.radarLatitude) * EARTH_RADIUS_METERS
        val userEast = Math.toRadians(userLongitude - index.radarLongitude) *
                EARTH_RADIUS_METERS * cos(Math.toRadians(index.radarLatitude))

        var best = 0
        var bestSquared = Double.MAX_VALUE
        for (i in 0 until index.size) {
            val dx = index.eastMeters[i] - userEast
            val dy = index.northMeters[i] - userNorth
            val squared = dx * dx + dy * dy
            if (squared < bestSquared) {
                bestSquared = squared
                best = i
            }
        }

        val dx = index.eastMeters[best] - userEast
        val dy = index.northMeters[best] - userNorth
        return TargetFix(
            distanceMeters = sqrt(bestSquared).toFloat(),
            bearingDegrees = bearing(dx, dy),
            dbz = index.dbz[best]
        )
    }

    fun radarFix(
        index: StormIndex,
        userLatitude: Double,
        userLongitude: Double
    ): TargetFix {
        val userNorth = Math.toRadians(userLatitude - index.radarLatitude) * EARTH_RADIUS_METERS
        val userEast = Math.toRadians(userLongitude - index.radarLongitude) *
                EARTH_RADIUS_METERS * cos(Math.toRadians(index.radarLatitude))
        return TargetFix(
            distanceMeters = sqrt(userEast * userEast + userNorth * userNorth).toFloat(),
            bearingDegrees = bearing(-userEast, -userNorth)
        )
    }

    fun compassPoint(bearingDegrees: Float): String {
        val slot = ((bearingDegrees / 22.5f) + 0.5f).toInt() % 16
        return points[slot]
    }

    private fun bearing(east: Double, north: Double): Float =
        ((Math.toDegrees(atan2(east, north)) + 360.0) % 360.0).toFloat()
}