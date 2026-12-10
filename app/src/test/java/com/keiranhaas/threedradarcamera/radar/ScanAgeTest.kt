package com.keiranhaas.threedradarcamera.radar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanAgeTest {

    private val scan = 1_000_000_000_000L

    @Test
    fun describesFreshScan() {
        assertEquals("Scan just now", ScanAge.describe(scan + 20_000L, scan))
    }

    @Test
    fun describesMinutesAndHours() {
        assertEquals("Scan 3 min ago", ScanAge.describe(scan + 185_000L, scan))
        assertEquals("Scan 1 h 15 min ago", ScanAge.describe(scan + 75 * 60_000L, scan))
    }

    @Test
    fun clockSkewNeverGoesNegative() {
        assertEquals(0L, ScanAge.ageMinutes(scan - 5_000L, scan))
    }

    @Test
    fun staleAfterThreshold() {
        assertFalse(ScanAge.isStale(scan + 19 * 60_000L, scan))
        assertTrue(ScanAge.isStale(scan + 20 * 60_000L, scan))
    }
}