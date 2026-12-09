package com.keiranhaas.threedradarcamera.ar

import android.os.SystemClock
import com.google.ar.core.GeospatialPose
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class UserPose(
    val latitude: Double,
    val longitude: Double,
    val headingDegrees: Float,
    val headingAccuracyDegrees: Float,
    val horizontalAccuracyMeters: Float
)

class PoseSmoother {

    private var sinHeading = 0.0
    private var cosHeading = 0.0
    private var started = false
    private var lastPostMillis = 0L

    fun update(pose: GeospatialPose): UserPose? {
        val q = pose.eastUpSouthQuaternion
        val x = q[0].toDouble()
        val y = q[1].toDouble()
        val z = q[2].toDouble()
        val w = q[3].toDouble()

        val east = -2.0 * w * y - 2.0 * x * z
        val north = 1.0 - 2.0 * x * x - 2.0 * y * y

        if (hypot(east, north) > MIN_HORIZONTAL_COMPONENT) {
            val raw = atan2(east, north)
            if (!started) {
                sinHeading = sin(raw)
                cosHeading = cos(raw)
                started = true
            } else {
                sinHeading += (sin(raw) - sinHeading) * SMOOTHING
                cosHeading += (cos(raw) - cosHeading) * SMOOTHING
            }
        }

        if (!started) return null

        val now = SystemClock.elapsedRealtime()
        if (now - lastPostMillis < POST_INTERVAL_MS) return null
        lastPostMillis = now

        val heading = ((Math.toDegrees(atan2(sinHeading, cosHeading)) + 360.0) % 360.0).toFloat()
        return UserPose(
            latitude = pose.latitude,
            longitude = pose.longitude,
            headingDegrees = heading,
            headingAccuracyDegrees = pose.orientationYawAccuracy.toFloat(),
            horizontalAccuracyMeters = pose.horizontalAccuracy.toFloat()
        )
    }

    private companion object {
        const val SMOOTHING = 0.25
        const val MIN_HORIZONTAL_COMPONENT = 0.2
        const val POST_INTERVAL_MS = 100L
    }
}