package com.keiranhaas.threedradarcamera.radar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StormLocatorTest {

    private val volume = SyntheticRadar.create(35.0, -97.0, 300.0, 300.0, true)

    @Test
    fun syntheticStormIsFoundNorthNortheast() {
        val index = StormLocator.build(volume)
        assertTrue(index.size > 0)

        val fix = StormLocator.nearestStorm(index, 35.0, -97.0)
        assertNotNull(fix)
        assertTrue("distance ${fix!!.distanceMeters}", fix.distanceMeters in 18_000f..27_000f)
        assertTrue("bearing ${fix.bearingDegrees}", fix.bearingDegrees in 20f..45f)
        assertTrue(fix.dbz >= StormLocator.STORM_DBZ)
    }

    @Test
    fun movingTowardTheStormShortensTheDistance() {
        val index = StormLocator.build(volume)
        val far = StormLocator.nearestStorm(index, 35.0, -97.0)!!
        val near = StormLocator.nearestStorm(index, 35.1, -96.95)!!
        assertTrue(near.distanceMeters < far.distanceMeters)
    }

    @Test
    fun highThresholdFindsNothing() {
        val index = StormLocator.build(volume, 200f)
        assertEquals(0, index.size)
        assertNull(StormLocator.nearestStorm(index, 35.0, -97.0))
    }

    @Test
    fun radarFixPointsBackAtTheRadar() {
        val index = StormLocator.build(volume)
        val fix = StormLocator.radarFix(index, 35.0, -96.0)
        assertEquals(270f, fix.bearingDegrees, 1f)
        assertTrue(fix.distanceMeters in 85_000f..95_000f)
    }

    @Test
    fun compassPointsRoundCorrectly() {
        assertEquals("N", StormLocator.compassPoint(0f))
        assertEquals("N", StormLocator.compassPoint(359f))
        assertEquals("NNE", StormLocator.compassPoint(28f))
        assertEquals("E", StormLocator.compassPoint(90f))
        assertEquals("WSW", StormLocator.compassPoint(238f))
    }
}