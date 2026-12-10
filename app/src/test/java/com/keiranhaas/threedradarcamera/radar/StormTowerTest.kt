package com.keiranhaas.threedradarcamera.radar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class StormTowerTest {

    private fun sphereField(size: Int, radius: Float): TowerField {
        val center = (size - 1) / 2f
        val values = FloatArray(size * size * size)
        val positions = FloatArray(size * size * size * 3)
        for (k in 0 until size) for (j in 0 until size) for (i in 0 until size) {
            val index = (k * size + j) * size + i
            val dx = i - center
            val dy = j - center
            val dz = k - center
            values[index] = 10f - sqrt(dx * dx + dy * dy + dz * dz)
            positions[index * 3] = dx
            positions[index * 3 + 1] = dy
            positions[index * 3 + 2] = dz
        }
        return TowerField(size, size, size, 1f, values, positions)
    }

    @Test
    fun sphereSurfaceIsClosedAndFacesOutward() {
        val field = sphereField(21, 5f)
        val list = Isosurface.extract(field, 5f, 1_000_000)
        assertNotNull(list)
        assertTrue(list!!.count > 200)

        for (t in 0 until list.count) {
            val b = t * 9
            val d = list.data
            val cx = (d[b] + d[b + 3] + d[b + 6]) / 3f
            val cy = (d[b + 1] + d[b + 4] + d[b + 7]) / 3f
            val cz = (d[b + 2] + d[b + 5] + d[b + 8]) / 3f
            val radius = sqrt(cx * cx + cy * cy + cz * cz)
            assertEquals(5f, radius, 0.45f)

            val ux = d[b + 3] - d[b]
            val uy = d[b + 4] - d[b + 1]
            val uz = d[b + 5] - d[b + 2]
            val vx = d[b + 6] - d[b]
            val vy = d[b + 7] - d[b + 1]
            val vz = d[b + 8] - d[b + 2]
            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx
            assertTrue("triangle $t faces inward", nx * cx + ny * cy + nz * cz > 0f)
        }
    }

    @Test
    fun triangleBudgetIsRespected() {
        assertNull(Isosurface.extract(sphereField(21, 5f), 5f, 50))
    }

    @Test
    fun emptyFieldHasNoSurface() {
        val field = sphereField(9, 1f)
        val list = Isosurface.extract(field, 50f, 1000)
        assertEquals(0, list!!.count)
    }

    private val volume = SyntheticRadar.create(35.0, -97.0, 300.0, 300.0, true)
    private val zone = TowerZone(15_000f, 25_000f, 40_000f)

    @Test
    fun syntheticStormBuildsATower() {
        val mesh = StormTowerBuilder.build(volume, zone, true)
        assertNotNull(mesh)
        assertTrue(mesh!!.outerTriangles > 500)
        assertTrue(mesh.coreTriangles > 0)
        assertTrue(mesh.triangleCount <= StormTowerBuilder.MAX_TRIANGLES)
        assertTrue(mesh.chunks.all { it.vertexCount in 3..65_535 && it.vertexCount % 3 == 0 })
        assertTrue(mesh.chunks.all { it.materialIndex in 0 until TowerStyle.MATERIAL_COUNT })
    }

    @Test
    fun coresCanBeSwitchedOff() {
        val mesh = StormTowerBuilder.build(volume, zone, false)!!
        assertEquals(0, mesh.coreTriangles)
        assertTrue(mesh.chunks.all { it.materialIndex < TowerStyle.OUTER_MATERIALS })
    }

    @Test
    fun emptySkyBuildsNoTriangles() {
        val mesh = StormTowerBuilder.build(volume, TowerZone(-90_000f, -90_000f, 40_000f), true)
        assertNotNull(mesh)
        assertEquals(0, mesh!!.triangleCount)
    }

    @Test
    fun zoneIsCentredOnTheNearestStorm() {
        val index = StormLocator.build(volume)
        val found = StormTowerBuilder.zoneFor(index, 35.0, -97.0)
        assertNotNull(found)
        assertEquals(15_000f, found!!.centerEastMeters, 6_000f)
        assertEquals(25_000f, found.centerNorthMeters, 6_000f)
    }

    @Test
    fun zoneContainsOnlyItsSquare() {
        assertTrue(zone.contains(15_000f, 25_000f))
        assertTrue(zone.contains(54_000f, 64_000f))
        assertTrue(!zone.contains(56_000f, 25_000f))
    }

    @Test
    fun styleMapsHeightsAndShades() {
        assertEquals(0, TowerStyle.heightBin(100f))
        assertEquals(2, TowerStyle.heightBin(7_000f))
        assertEquals(TowerStyle.HEIGHT_BINS - 1, TowerStyle.heightBin(20_000f))
        assertEquals(TowerStyle.SHADE_LEVELS - 1, TowerStyle.shadeLevel(0.35f, 0.85f, 0.40f))
        assertEquals(0, TowerStyle.shadeLevel(0f, -1f, 0f))
        for (m in 0 until TowerStyle.MATERIAL_COUNT) {
            assertEquals(4, TowerStyle.rgba(m).size)
        }
    }
}