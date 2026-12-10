package com.keiranhaas.threedradarcamera.ar

import kotlin.math.cos
import kotlin.math.sin

object HeadingCalibration {

    const val STEP_DEGREES = 1f
    const val LIMIT_DEGREES = 45f

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun clamp(offsetDegrees: Float): Float =
        offsetDegrees.coerceIn(-LIMIT_DEGREES, LIMIT_DEGREES)

    fun bearingWithOffset(bearingDegrees: Float, offsetDegrees: Float): Float =
        (((bearingDegrees + offsetDegrees) % 360f) + 360f) % 360f

    fun anchorQuaternion(clockwiseDegrees: Float): FloatArray {
        val half = Math.toRadians(clockwiseDegrees.toDouble()) / 2.0
        return floatArrayOf(0f, (-sin(half)).toFloat(), 0f, cos(half).toFloat())
    }

    fun rotateAboutUser(
        userLatitude: Double,
        userLongitude: Double,
        pointLatitude: Double,
        pointLongitude: Double,
        clockwiseDegrees: Float
    ): DoubleArray {
        val metersPerDegreeNorth = Math.toRadians(1.0) * EARTH_RADIUS_METERS
        val metersPerDegreeEast = metersPerDegreeNorth * cos(Math.toRadians(userLatitude))

        val east = (pointLongitude - userLongitude) * metersPerDegreeEast
        val north = (pointLatitude - userLatitude) * metersPerDegreeNorth

        val angle = Math.toRadians(clockwiseDegrees.toDouble())
        val rotatedEast = east * cos(angle) + north * sin(angle)
        val rotatedNorth = north * cos(angle) - east * sin(angle)

        return doubleArrayOf(
            userLatitude + rotatedNorth / metersPerDegreeNorth,
            userLongitude + rotatedEast / metersPerDegreeEast
        )
    }
}