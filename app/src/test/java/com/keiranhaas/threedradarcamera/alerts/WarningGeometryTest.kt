package com.keiranhaas.threedradarcamera.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WarningGeometryTest {

    private fun square(
        event: String,
        lat: Double,
        lon: Double,
        halfDegrees: Double,
        expires: Long = 0L
    ): Warning {
        val ring = doubleArrayOf(
            lon - halfDegrees, lat - halfDegrees,
            lon + halfDegrees, lat - halfDegrees,
            lon + halfDegrees, lat + halfDegrees,
            lon - halfDegrees, lat + halfDegrees,
            lon - halfDegrees, lat - halfDegrees
        )
        return Warning(event, "$event test", expires, listOf(ring))
    }

    @Test
    fun pointInsideSquareIsInside() {
        val result = WarningGeometry.evaluate(square("Tornado Warning", 35.0, -97.0, 0.1), 35.0, -97.0)
        assertTrue(result.inside)
        assertEquals(0f, result.distanceMeters, 0.001f)
    }

    @Test
    fun pointWestOfSquareIsOutsideWithDistanceAndBearing() {
        val warning = square("Tornado Warning", 35.0, -96.0, 0.1)
        val result = WarningGeometry.evaluate(warning, 35.0, -97.0)
        assertEquals(false, result.inside)
        assertEquals(90f, result.bearingDegrees, 2f)
        assertEquals(0.9 * 91_070.0, result.distanceMeters.toDouble(), 1_500.0)
    }

    @Test
    fun holeMakesPointOutside() {
        val outer = doubleArrayOf(-97.2, 34.8, -96.8, 34.8, -96.8, 35.2, -97.2, 35.2)
        val hole = doubleArrayOf(-97.05, 34.95, -96.95, 34.95, -96.95, 35.05, -97.05, 35.05)
        val warning = Warning("Severe Thunderstorm Warning", "", 0L, listOf(outer, hole))
        assertEquals(false, WarningGeometry.evaluate(warning, 35.0, -97.0).inside)
        assertEquals(true, WarningGeometry.evaluate(warning, 35.15, -97.0).inside)
    }

    @Test
    fun degenerateRingsAreIgnored() {
        val warning = Warning("Tornado Warning", "", 0L, listOf(doubleArrayOf(-97.0, 35.0, -96.9, 35.0)))
        val result = WarningGeometry.evaluate(warning, 35.0, -97.0)
        assertEquals(false, result.inside)
        assertEquals(Float.MAX_VALUE, result.distanceMeters, 0f)
    }

    @Test
    fun insideBeatsNearAndHigherSeverityWins() {
        val tornado = square("Tornado Warning", 35.0, -97.0, 0.1)
        val severe = square("Severe Thunderstorm Warning", 35.0, -97.0, 0.2)
        val nearby = square("Flash Flood Warning", 35.0, -96.6, 0.05)
        val best = WarningGeometry.mostRelevant(listOf(nearby, severe, tornado), 35.0, -97.0, 1_000L)
        assertNotNull(best)
        assertSame(tornado, best!!.warning)
    }

    @Test
    fun nearestOutsideWarningIsChosenWithinRange() {
        val close = square("Severe Thunderstorm Warning", 35.0, -96.5, 0.05)
        val far = square("Tornado Warning", 35.0, -95.0, 0.05)
        val best = WarningGeometry.mostRelevant(listOf(far, close), 35.0, -97.0, 1_000L)
        assertSame(close, best!!.warning)
        assertTrue(best.distanceMeters < WarningGeometry.NEAR_METERS)
    }

    @Test
    fun expiredWarningsAreIgnored() {
        val expired = square("Tornado Warning", 35.0, -97.0, 0.1, expires = 500L)
        assertNull(WarningGeometry.mostRelevant(listOf(expired), 35.0, -97.0, 1_000L))
    }

    @Test
    fun nothingNearbyReturnsNull() {
        val far = square("Tornado Warning", 40.0, -90.0, 0.1)
        assertNull(WarningGeometry.mostRelevant(listOf(far), 35.0, -97.0, 1_000L))
    }
}