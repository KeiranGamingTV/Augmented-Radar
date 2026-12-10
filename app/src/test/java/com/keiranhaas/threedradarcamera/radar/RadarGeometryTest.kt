package com.keiranhaas.threedradarcamera.radar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarGeometryTest {

    private val frame = RadarGeometry.SiteFrame(35.0, 0.0)
    private val out = FloatArray(3)

    @Test
    fun eastAzimuthPointsEast() {
        frame.toScene(10_000.0, 90.0, 0.0, out, 0)
        assertEquals(10_000f, out[0], 20f)
        assertEquals(0f, out[2], 1f)
    }

    @Test
    fun northAzimuthPointsNorthWhichIsNegativeZ() {
        frame.toScene(10_000.0, 0.0, 0.0, out, 0)
        assertEquals(0f, out[0], 1f)
        assertEquals(-10_000f, out[2], 20f)
    }

    @Test
    fun heightIsRelativeToTheSiteTangentPlane() {
        frame.toScene(100_000.0, 0.0, 0.0, out, 0)
        assertTrue("height was ${out[1]}", out[1] in -215f..-180f)
    }

    @Test
    fun higherElevationIsHigher() {
        val low = FloatArray(3)
        val high = FloatArray(3)
        frame.toScene(50_000.0, 45.0, 0.5, low, 0)
        frame.toScene(50_000.0, 45.0, 2.4, high, 0)
        assertTrue(high[1] > low[1])
    }
}