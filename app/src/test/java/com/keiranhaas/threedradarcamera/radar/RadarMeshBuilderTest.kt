package com.keiranhaas.threedradarcamera.radar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarMeshBuilderTest {

    private val volume = SyntheticRadar.create(35.0, -97.0, 300.0, 300.0, true)

    @Test
    fun syntheticVolumeBuildsGeometry() {
        val mesh = RadarMeshBuilder.build(volume, RadarDisplaySettings())
        assertTrue(mesh.triangleCount > 0)
        assertTrue(mesh.layers.all { it.rendered })
        assertTrue(mesh.chunks.isNotEmpty())
    }

    @Test
    fun higherMinimumReflectivityMakesFewerTriangles() {
        val loose = RadarMeshBuilder.build(volume, RadarDisplaySettings(minimumDbz = 5f))
        val strict = RadarMeshBuilder.build(volume, RadarDisplaySettings(minimumDbz = 40f))
        assertTrue(strict.triangleCount < loose.triangleCount)
    }

    @Test
    fun shorterRangeMakesFewerTriangles() {
        val wide = RadarMeshBuilder.build(volume, RadarDisplaySettings(maximumRangeMeters = 230_000f))
        val narrow = RadarMeshBuilder.build(volume, RadarDisplaySettings(maximumRangeMeters = 15_000f))
        assertTrue(narrow.triangleCount < wide.triangleCount)
    }

    @Test
    fun tinyBudgetOmitsLayersInsteadOfExceedingIt() {
        val mesh = RadarMeshBuilder.build(volume, RadarDisplaySettings(maximumTriangles = 2_000))
        assertTrue(mesh.triangleCount <= 2_000)
        assertTrue(mesh.omittedElevationNumbers.isNotEmpty())
    }

    @Test
    fun impossibleThresholdProducesNoGeometry() {
        val mesh = RadarMeshBuilder.build(volume, RadarDisplaySettings(minimumDbz = 150f))
        assertEquals(0, mesh.triangleCount)
    }

    @Test
    fun exclusionZoneRemovesGeometryInsideIt() {
        val full = RadarMeshBuilder.build(volume, RadarDisplaySettings())
        val zone = TowerZone(15_000f, 25_000f, 40_000f)
        val cut = RadarMeshBuilder.build(volume, RadarDisplaySettings(exclusion = zone))
        assertTrue(cut.triangleCount < full.triangleCount)
    }
}