package com.keiranhaas.threedradarcamera.ar

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot

class HeadingCalibrationTest {

    private fun offsetMeters(lat0: Double, lon0: Double, lat: Double, lon: Double): Pair<Double, Double> {
        val north = Math.toRadians(lat - lat0) * 6_371_000.0
        val east = Math.toRadians(lon - lon0) * 6_371_000.0 * cos(Math.toRadians(lat0))
        return Pair(east, north)
    }

    @Test
    fun ninetyDegreesClockwiseTurnsNorthIntoEast() {
        val result = HeadingCalibration.rotateAboutUser(35.0, -97.0, 35.1, -97.0, 90f)
        val (east, north) = offsetMeters(35.0, -97.0, result[0], result[1])
        assertEquals(11_119.5, east, 30.0)
        assertEquals(0.0, north, 30.0)
    }

    @Test
    fun rotationPreservesDistance() {
        val before = offsetMeters(35.0, -97.0, 35.3, -96.6)
        val result = HeadingCalibration.rotateAboutUser(35.0, -97.0, 35.3, -96.6, 7f)
        val after = offsetMeters(35.0, -97.0, result[0], result[1])
        assertEquals(hypot(before.first, before.second), hypot(after.first, after.second), 5.0)
    }

    @Test
    fun zeroOffsetLeavesPointAlone() {
        val result = HeadingCalibration.rotateAboutUser(35.0, -97.0, 35.3, -96.6, 0f)
        assertEquals(35.3, result[0], 1e-9)
        assertEquals(-96.6, result[1], 1e-9)
    }

    @Test
    fun bearingsWrapAndOffsetsClamp() {
        assertEquals(5f, HeadingCalibration.bearingWithOffset(358f, 7f), 0.001f)
        assertEquals(355f, HeadingCalibration.bearingWithOffset(2f, -7f), 0.001f)
        assertEquals(45f, HeadingCalibration.clamp(90f), 0.001f)
        assertEquals(-45f, HeadingCalibration.clamp(-90f), 0.001f)
    }

    @Test
    fun quaternionIsUnitAndRotatesAboutUp() {
        val q = HeadingCalibration.anchorQuaternion(30f)
        assertEquals(0f, q[0], 1e-6f)
        assertEquals(0f, q[2], 1e-6f)
        assertEquals(1f, q[1] * q[1] + q[3] * q[3], 1e-5f)
        assertEquals(true, q[1] < 0f)
    }
}