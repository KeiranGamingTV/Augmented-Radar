package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarVolume
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

class MotionVector(
    val eastMetersPerSecond: Float,
    val northMetersPerSecond: Float,
    val correlation: Float,
    val intervalSeconds: Long
) {
    val speedMetersPerSecond: Float
        get() = hypot(eastMetersPerSecond, northMetersPerSecond)

    val towardBearingDegrees: Float
        get() = ((Math.toDegrees(atan2(eastMetersPerSecond.toDouble(), northMetersPerSecond.toDouble())) + 360.0) % 360.0).toFloat()
}

enum class ArrivalKind { NO_STORM, OVERHEAD, STATIONARY, ARRIVING, PASSING, MOVING_AWAY }

class Arrival(
    val kind: ArrivalKind,
    val minutes: Float = Float.NaN,
    val missMeters: Float = Float.NaN,
    val missBearingDegrees: Float = Float.NaN
)

class ReflectivityField(
    val size: Int,
    val cellMeters: Float,
    val values: FloatArray
) {
    val activeCells: Int by lazy { values.count { it > 0f } }
}

object StormMotion {

    const val TRACK_DBZ = 20f
    const val CELL_METERS = 1000f
    const val WINDOW_CELLS = 80
    const val MIN_RANGE_METERS = 15_000f
    const val MAX_TRACK_ELEVATION_DEGREES = 4f
    const val MIN_INTERVAL_SECONDS = 120L
    const val MAX_INTERVAL_SECONDS = 1_200L
    const val MIN_CORRELATION = 0.4f
    const val MIN_ACTIVE_CELLS = 40
    const val MIN_OVERLAP_CELLS = 1_500
    const val MAX_SHIFT_CELLS = 24
    const val MAX_SPEED_METERS_PER_SECOND = 40f
    const val STATIONARY_SPEED_METERS_PER_SECOND = 1.5f
    const val CORRIDOR_METERS = 3_000f
    const val OVERHEAD_METERS = 1_500f
    const val HORIZON_SECONDS = 4 * 3600f

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun buildField(
        volume: RadarVolume,
        centerEastMeters: Float,
        centerNorthMeters: Float
    ): ReflectivityField {
        val frame = RadarGeometry.SiteFrame(volume.radarLatitude, volume.feedhornHeightMeters)
        val values = FloatArray(WINDOW_CELLS * WINDOW_CELLS)
        val scratch = FloatArray(3)
        val originEast = centerEastMeters - WINDOW_CELLS * CELL_METERS / 2f
        val originNorth = centerNorthMeters - WINDOW_CELLS * CELL_METERS / 2f

        for (sweep in volume.sweeps) {
            if (sweep.elevationDegrees > MAX_TRACK_ELEVATION_DEGREES) continue
            for (radial in 0 until sweep.radialCount) {
                val azimuth = sweep.azimuthDegrees[radial].toDouble()
                val elevation = sweep.radialElevationDegrees[radial].toDouble()
                for (gate in 0 until sweep.gateCount) {
                    val range = sweep.gateCenterRangeMeters(gate)
                    if (range < MIN_RANGE_METERS) continue
                    val dbz = sweep.dbzAt(radial, gate)
                    if (dbz.isNaN() || dbz < TRACK_DBZ) continue

                    frame.toScene(range.toDouble(), azimuth, elevation, scratch, 0)
                    val east = scratch[0]
                    val north = -scratch[2]

                    val x = floor((east - originEast) / CELL_METERS).toInt()
                    val y = floor((north - originNorth) / CELL_METERS).toInt()
                    if (x < 0 || y < 0 || x >= WINDOW_CELLS || y >= WINDOW_CELLS) continue

                    val strength = dbz - TRACK_DBZ + 1f
                    val index = y * WINDOW_CELLS + x
                    if (strength > values[index]) values[index] = strength
                }
            }
        }
        return ReflectivityField(WINDOW_CELLS, CELL_METERS, values)
    }

    fun estimate(
        previous: RadarVolume,
        current: RadarVolume,
        centerEastMeters: Float,
        centerNorthMeters: Float
    ): MotionVector? {
        if (previous.radarId != current.radarId) return null
        val interval = (current.generatedAtMillis - previous.generatedAtMillis) / 1000L
        if (interval < MIN_INTERVAL_SECONDS || interval > MAX_INTERVAL_SECONDS) return null

        val before = buildField(previous, centerEastMeters, centerNorthMeters)
        val after = buildField(current, centerEastMeters, centerNorthMeters)
        return estimateFromFields(before, after, interval)
    }

    fun estimateFromFields(
        previous: ReflectivityField,
        current: ReflectivityField,
        intervalSeconds: Long
    ): MotionVector? {
        if (intervalSeconds <= 0L) return null
        if (previous.activeCells < MIN_ACTIVE_CELLS || current.activeCells < MIN_ACTIVE_CELLS) return null

        val n = previous.size
        val maxShift = minOf(
            MAX_SHIFT_CELLS,
            ceil(MAX_SPEED_METERS_PER_SECOND * intervalSeconds / previous.cellMeters).toInt()
        )
        val span = 2 * maxShift + 1
        val scores = FloatArray(span * span) { Float.NEGATIVE_INFINITY }

        var bestScore = Float.NEGATIVE_INFINITY
        var bestX = 0
        var bestY = 0

        for (dy in -maxShift..maxShift) {
            for (dx in -maxShift..maxShift) {
                val score = correlation(previous.values, current.values, n, dx, dy)
                scores[(dy + maxShift) * span + (dx + maxShift)] = score
                if (score > bestScore) {
                    bestScore = score
                    bestX = dx
                    bestY = dy
                }
            }
        }

        if (bestScore < MIN_CORRELATION) return null

        var shiftX = bestX.toFloat()
        var shiftY = bestY.toFloat()

        if (bestX > -maxShift && bestX < maxShift) {
            shiftX += parabolicOffset(
                scores[(bestY + maxShift) * span + (bestX - 1 + maxShift)],
                bestScore,
                scores[(bestY + maxShift) * span + (bestX + 1 + maxShift)]
            )
        }
        if (bestY > -maxShift && bestY < maxShift) {
            shiftY += parabolicOffset(
                scores[(bestY - 1 + maxShift) * span + (bestX + maxShift)],
                bestScore,
                scores[(bestY + 1 + maxShift) * span + (bestX + maxShift)]
            )
        }

        return MotionVector(
            eastMetersPerSecond = shiftX * previous.cellMeters / intervalSeconds,
            northMetersPerSecond = shiftY * previous.cellMeters / intervalSeconds,
            correlation = bestScore,
            intervalSeconds = intervalSeconds
        )
    }

    fun arrival(
        index: StormIndex,
        motion: MotionVector,
        userLatitude: Double,
        userLongitude: Double
    ): Arrival {
        if (index.size == 0) return Arrival(ArrivalKind.NO_STORM)

        val userNorth = Math.toRadians(userLatitude - index.radarLatitude) * EARTH_RADIUS_METERS
        val userEast = Math.toRadians(userLongitude - index.radarLongitude) *
                EARTH_RADIUS_METERS * cos(Math.toRadians(index.radarLatitude))

        var nearestSquared = Double.MAX_VALUE
        for (i in 0 until index.size) {
            val dx = index.eastMeters[i] - userEast
            val dy = index.northMeters[i] - userNorth
            val squared = dx * dx + dy * dy
            if (squared < nearestSquared) nearestSquared = squared
        }
        if (sqrt(nearestSquared) <= OVERHEAD_METERS) return Arrival(ArrivalKind.OVERHEAD)

        val speed = motion.speedMetersPerSecond
        if (speed < STATIONARY_SPEED_METERS_PER_SECOND) return Arrival(ArrivalKind.STATIONARY)

        val ux = motion.eastMetersPerSecond / speed
        val uy = motion.northMetersPerSecond / speed
        val maxAlong = speed * HORIZON_SECONDS

        var bestAlong = Double.MAX_VALUE
        var bestCross = Double.MAX_VALUE
        var bestCrossEast = 0.0
        var bestCrossNorth = 0.0
        var found = false
        var foundInCorridor = false
        var corridorAlong = Double.MAX_VALUE

        for (i in 0 until index.size) {
            val qx = index.eastMeters[i] - userEast
            val qy = index.northMeters[i] - userNorth
            val along = -(qx * ux + qy * uy)
            if (along < 0.0 || along > maxAlong) continue

            val perpX = qx + ux * along
            val perpY = qy + uy * along
            val cross = hypot(perpX, perpY)

            if (cross <= CORRIDOR_METERS && along < corridorAlong) {
                corridorAlong = along
                foundInCorridor = true
            }
            if (cross < bestCross) {
                bestCross = cross
                bestAlong = along
                bestCrossEast = perpX
                bestCrossNorth = perpY
                found = true
            }
        }

        if (foundInCorridor) {
            return Arrival(
                ArrivalKind.ARRIVING,
                minutes = (corridorAlong / speed / 60.0).toFloat()
            )
        }
        if (found) {
            val bearing = ((Math.toDegrees(atan2(bestCrossEast, bestCrossNorth)) + 360.0) % 360.0).toFloat()
            return Arrival(
                ArrivalKind.PASSING,
                minutes = (bestAlong / speed / 60.0).toFloat(),
                missMeters = bestCross.toFloat(),
                missBearingDegrees = bearing
            )
        }
        return Arrival(ArrivalKind.MOVING_AWAY)
    }

    fun nearestCell(
        index: StormIndex,
        userLatitude: Double,
        userLongitude: Double
    ): FloatArray? {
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
        return floatArrayOf(index.eastMeters[best], index.northMeters[best])
    }

    private fun parabolicOffset(left: Float, center: Float, right: Float): Float {
        if (left == Float.NEGATIVE_INFINITY || right == Float.NEGATIVE_INFINITY) return 0f
        val denominator = left - 2f * center + right
        if (abs(denominator) < 1e-6f) return 0f
        return (0.5f * (left - right) / denominator).coerceIn(-0.5f, 0.5f)
    }

    private fun correlation(
        previous: FloatArray,
        current: FloatArray,
        n: Int,
        dx: Int,
        dy: Int
    ): Float {
        val xStart = maxOf(0, -dx)
        val xEnd = minOf(n, n - dx)
        val yStart = maxOf(0, -dy)
        val yEnd = minOf(n, n - dy)
        val count = (xEnd - xStart) * (yEnd - yStart)
        if (count < MIN_OVERLAP_CELLS) return Float.NEGATIVE_INFINITY

        var sumA = 0.0
        var sumB = 0.0
        var sumAB = 0.0
        var sumAA = 0.0
        var sumBB = 0.0
        for (y in yStart until yEnd) {
            val rowA = y * n
            val rowB = (y + dy) * n + dx
            for (x in xStart until xEnd) {
                val a = previous[rowA + x].toDouble()
                val b = current[rowB + x].toDouble()
                sumA += a
                sumB += b
                sumAB += a * b
                sumAA += a * a
                sumBB += b * b
            }
        }

        val covariance = sumAB - sumA * sumB / count
        val varianceA = sumAA - sumA * sumA / count
        val varianceB = sumBB - sumB * sumB / count
        if (varianceA <= 1e-9 || varianceB <= 1e-9) return Float.NEGATIVE_INFINITY
        return (covariance / sqrt(varianceA * varianceB)).toFloat()
    }
}