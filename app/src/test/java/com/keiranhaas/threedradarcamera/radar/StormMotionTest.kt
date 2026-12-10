package com.keiranhaas.threedradarcamera.radar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StormMotionTest {

    private fun blobField(): ReflectivityField {
        val n = StormMotion.WINDOW_CELLS
        val values = FloatArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val dx1 = x - 30.0
            val dy1 = y - 35.0
            val dx2 = x - 45.0
            val dy2 = y - 25.0
            val a = 25.0 * Math.exp(-(dx1 * dx1 + dy1 * dy1) / 60.0)
            val b = 18.0 * Math.exp(-(dx2 * dx2 + dy2 * dy2) / 25.0)
            values[y * n + x] = (a + b).toFloat().let { if (it < 1f) 0f else it }
        }
        return ReflectivityField(n, StormMotion.CELL_METERS, values)
    }

    private fun shifted(field: ReflectivityField, dx: Int, dy: Int): ReflectivityField {
        val n = field.size
        val out = FloatArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val sx = x - dx
            val sy = y - dy
            if (sx in 0 until n && sy in 0 until n) out[y * n + x] = field.values[sy * n + sx]
        }
        return ReflectivityField(n, field.cellMeters, out)
    }

    private fun cellsMoved(m: MotionVector, seconds: Long): Pair<Float, Float> =
        Pair(
            m.eastMetersPerSecond * seconds / StormMotion.CELL_METERS,
            m.northMetersPerSecond * seconds / StormMotion.CELL_METERS
        )

    @Test
    fun recoversIntegerShift() {
        val field = blobField()
        val motion = StormMotion.estimateFromFields(field, shifted(field, 5, -3), 360)
        assertNotNull(motion)
        val (east, north) = cellsMoved(motion!!, 360)
        assertEquals(5f, east, 0.1f)
        assertEquals(-3f, north, 0.1f)
        assertTrue(motion.correlation > 0.95f)
    }

    @Test
    fun recoversHalfCellShift() {
        val field = blobField()
        val a = shifted(field, 3, 0)
        val b = shifted(field, 4, 0)
        val blended = ReflectivityField(
            field.size,
            field.cellMeters,
            FloatArray(field.values.size) { (a.values[it] + b.values[it]) / 2f }
        )
        val motion = StormMotion.estimateFromFields(field, blended, 360)!!
        assertEquals(3.5f, cellsMoved(motion, 360).first, 0.2f)
    }

    @Test
    fun speedAndDirectionAreReported() {
        val field = blobField()
        val motion = StormMotion.estimateFromFields(field, shifted(field, 0, 6), 360)!!
        assertEquals(6000f / 360f, motion.speedMetersPerSecond, 0.3f)
        assertEquals(0f, motion.towardBearingDegrees, 3f)
    }

    @Test
    fun emptyFieldsGiveNoMotion() {
        val n = StormMotion.WINDOW_CELLS
        val empty = ReflectivityField(n, StormMotion.CELL_METERS, FloatArray(n * n))
        assertNull(StormMotion.estimateFromFields(empty, empty, 360))
    }

    @Test
    fun unrelatedFieldsGiveNoMotion() {
        val field = blobField()
        val n = field.size
        val noise = ReflectivityField(
            n,
            field.cellMeters,
            FloatArray(n * n) { if ((it * 7919) % 13 == 0) 5f else 0f }
        )
        assertNull(StormMotion.estimateFromFields(field, noise, 360))
    }

    private fun index(east: FloatArray, north: FloatArray) =
        StormIndex(35.0, -97.0, false, east, north, FloatArray(east.size) { 40f })

    private val movingWest = MotionVector(-10f, 0f, 0.9f, 300)

    @Test
    fun stormAheadOfUserIsArriving() {
        val east = FloatArray(5) { 10_000f + it * 500f }
        val arrival = StormMotion.arrival(index(east, FloatArray(5)), movingWest, 35.0, -97.0)
        assertEquals(ArrivalKind.ARRIVING, arrival.kind)
        assertEquals(16.7f, arrival.minutes, 0.2f)
    }

    @Test
    fun stormOffToTheSidePasses() {
        val east = FloatArray(5) { 10_000f + it * 500f }
        val arrival = StormMotion.arrival(index(east, FloatArray(5) { 15_000f }), movingWest, 35.0, -97.0)
        assertEquals(ArrivalKind.PASSING, arrival.kind)
        assertEquals(15_000f, arrival.missMeters, 100f)
        assertEquals(0f, arrival.missBearingDegrees, 2f)
    }

    @Test
    fun stormBehindUserIsMovingAway() {
        val west = FloatArray(5) { -10_000f - it * 500f }
        val arrival = StormMotion.arrival(index(west, FloatArray(5)), movingWest, 35.0, -97.0)
        assertEquals(ArrivalKind.MOVING_AWAY, arrival.kind)
    }

    @Test
    fun stormOnTopOfUserIsOverhead() {
        val arrival = StormMotion.arrival(index(floatArrayOf(300f), floatArrayOf(400f)), movingWest, 35.0, -97.0)
        assertEquals(ArrivalKind.OVERHEAD, arrival.kind)
    }

    @Test
    fun slowStormIsStationary() {
        val east = FloatArray(5) { 10_000f }
        val arrival = StormMotion.arrival(index(east, FloatArray(5)), MotionVector(-0.5f, 0f, 0.9f, 300), 35.0, -97.0)
        assertEquals(ArrivalKind.STATIONARY, arrival.kind)
    }

    @Test
    fun noCellsMeansNoStorm() {
        val arrival = StormMotion.arrival(index(FloatArray(0), FloatArray(0)), movingWest, 35.0, -97.0)
        assertEquals(ArrivalKind.NO_STORM, arrival.kind)
    }
}