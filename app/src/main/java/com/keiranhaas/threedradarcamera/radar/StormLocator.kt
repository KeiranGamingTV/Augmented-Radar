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

    const val STORM_DBZ = 35f
    const val MIN_TILTS = 4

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
        var tilts = IntArray(4096)
        var lastSweep = IntArray(4096)
        var count = 0

        for ((sweepIndex, sweep) in volume.sweeps.withIndex()) {
            for (radial in 0 until sweep.radialCount) {
                val azimuth = sweep.azimuthDegrees[radial].toDouble()
                val elevation = sweep.radialElevationDegrees[radial].toDouble()
                for (gate in 0 until sweep.gateCount) {
                    val dbz = sweep.dbzAt(radial, gate)
                    if (dbz > peak[existing]) peak[existing] = dbz
                    if (lastSweep[existing] != sweepIndex) {
                        lastSweep[existing] = sweepIndex
                        tilts[existing]++
                    }
                    continue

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
                        if (lastSweep[existing] != sweepIndex) {
                            lastSweep[existing] = sweepIndex
                            tilts[existing]++
                        }
                        continue
                    }

                    if (count == east.size) {
                        east = east.copyOf(count * 2)
                        north = north.copyOf(count * 2)
                        peak = peak.copyOf(count * 2)
                        tilts = tilts.copyOf(count * 2)
                        lastSweep = lastSweep.copyOf(count * 2)
                    }
                    east[count] = e
                    north[count] = n
                    peak[count] = dbz
                    tilts[count] = 1
                    lastSweep[count] = sweepIndex
                    slots[key] = count
                    count++
                }
            }
        }

        val required = if (volume.sweeps.size >= MIN_TILTS) MIN_TILTS else 1
        var kept = 0
        for (i in 0 until count) {
            if (tilts[i] >= required) {
                east[kept] = east[i]
                north[kept] = north[i]
                peak[kept] = peak[i]
                kept++
            }
        }

        return StormIndex(
            radarLatitude = volume.radarLatitude,
            radarLongitude = volume.radarLongitude,
            isSynthetic = volume.isSynthetic,
            eastMeters = east.copyOf(kept),
            northMeters = north.copyOf(kept),
            dbz = peak.copyOf(kept)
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