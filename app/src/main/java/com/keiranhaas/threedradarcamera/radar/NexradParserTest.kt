package com.keiranhaas.threedradarcamera.radar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.IOException

class NexradParserTest {

    private fun sample(): ByteArray? =
        javaClass.getResourceAsStream("/sample_volume.ar2v")?.use { it.readBytes() }

    @Test
    fun parsesSampleVolumeWhenPresent() {
        val bytes = sample()
        assumeNotNull(bytes)

        val volume = NexradLevel2Parser().parse(bytes!!)
        assertEquals(4, volume.radarId.length)
        assertTrue(volume.sweeps.isNotEmpty())
        assertTrue(volume.radarLatitude in 15.0..72.0)
        assertTrue(volume.radarLongitude in -180.0..-60.0 || volume.radarLongitude in 130.0..180.0)
        assertTrue(volume.pointCount > 0)
        volume.sweeps.forEach { sweep ->
            assertTrue(sweep.radialCount > 0)
            assertEquals(sweep.radialCount * sweep.gateCount, sweep.reflectivityTenths.size)
        }
    }

    @Test(expected = IOException::class)
    fun rejectsTinyFiles() {
        NexradLevel2Parser().parse(ByteArray(10))
    }

    @Test(expected = IOException::class)
    fun rejectsWrongSignature() {
        NexradLevel2Parser().parse(ByteArray(400) { 'X'.code.toByte() })
    }
}