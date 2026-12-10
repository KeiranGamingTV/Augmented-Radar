package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarSweep
import com.keiranhaas.threedradarcamera.model.RadarVolume
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

data class TowerZone(
    val centerEastMeters: Float,
    val centerNorthMeters: Float,
    val halfSizeMeters: Float
) {
    fun contains(eastMeters: Float, northMeters: Float): Boolean =
        abs(eastMeters - centerEastMeters) <= halfSizeMeters &&
                abs(northMeters - centerNorthMeters) <= halfSizeMeters
}

class TowerField(
    val nx: Int,
    val ny: Int,
    val nz: Int,
    val levelMeters: Float,
    val values: FloatArray,
    val positions: FloatArray
) {
    fun index(i: Int, j: Int, k: Int): Int = (k * ny + j) * nx + i
}

object TowerFieldBuilder {

    const val FLOOR_DBZ = 0f
    const val HORIZONTAL_CELL_METERS = 1000f
    const val VERTICAL_CELL_METERS = 500f
    const val MAX_HEIGHT_METERS = 18_000f

    private const val HALF_BEAM_DEGREES = 0.5f
    private const val EFFECTIVE_EARTH_FACTOR = 4.0 / 3.0

    fun build(volume: RadarVolume, zone: TowerZone, step: Int = 1): TowerField? {
        val layers = SweepLayers.build(volume.sweeps)
        if (layers.isEmpty()) return null

        val frame = RadarGeometry.SiteFrame(volume.radarLatitude, volume.feedhornHeightMeters)
        val cell = HORIZONTAL_CELL_METERS * step
        val level = VERTICAL_CELL_METERS * step
        val across = max(2, (2f * zone.halfSizeMeters / cell).roundToInt())
        val nx = across + 1
        val ny = nx
        val nz = (MAX_HEIGHT_METERS / level).toInt() + 1

        val values = FloatArray(nx * ny * nz)
        val positions = FloatArray(nx * ny * nz * 3)
        val sampler = Sampler(layers)
        val scratch = FloatArray(3)
        val originEast = zone.centerEastMeters - zone.halfSizeMeters
        val originNorth = zone.centerNorthMeters - zone.halfSizeMeters

        for (j in 0 until ny) {
            for (i in 0 until nx) {
                val east = originEast + i * cell
                val north = originNorth + j * cell
                val ground = hypot(east.toDouble(), north.toDouble())
                var azimuth = Math.toDegrees(atan2(east.toDouble(), north.toDouble()))
                if (azimuth < 0.0) azimuth += 360.0
                val azimuthRadians = Math.toRadians(azimuth)
                val effective =
                    frame.earthRadius(sin(azimuthRadians), cos(azimuthRadians)) * EFFECTIVE_EARTH_FACTOR
                val phi = ground / effective
                val sinPhi = sin(phi)
                val cosPhi = cos(phi)

                for (k in 0 until nz) {
                    val rho = effective + k * level
                    val x = rho * sinPhi
                    val y = rho * cosPhi - effective
                    val range = hypot(x, y)
                    val elevation = Math.toDegrees(atan2(y, x))
                    val index = (k * ny + j) * nx + i

                    values[index] = sampler.sample(
                        azimuth.toFloat(),
                        range.toFloat(),
                        elevation.toFloat()
                    )
                    frame.toScene(range, azimuth, elevation, scratch, 0)
                    positions[index * 3] = scratch[0]
                    positions[index * 3 + 1] = scratch[1]
                    positions[index * 3 + 2] = scratch[2]
                }
            }
        }

        smooth(values, nx, ny, nz)
        closeBorders(values, nx, ny, nz)
        return TowerField(nx, ny, nz, level, values, positions)
    }

    private fun smooth(values: FloatArray, nx: Int, ny: Int, nz: Int) {
        val raw = values.copyOf()
        val temp = FloatArray(values.size)
        pass(values, temp, nx, ny, nz, 1)
        pass(temp, values, nx, ny, nz, nx)
        pass(values, temp, nx, ny, nz, nx * ny)
        for (index in values.indices) values[index] = max(raw[index], temp[index])
    }

    private fun pass(
        source: FloatArray,
        target: FloatArray,
        nx: Int,
        ny: Int,
        nz: Int,
        stride: Int
    ) {
        for (k in 0 until nz) {
            for (j in 0 until ny) {
                for (i in 0 until nx) {
                    val index = (k * ny + j) * nx + i
                    val position = when (stride) {
                        1 -> i
                        nx -> j
                        else -> k
                    }
                    val limit = when (stride) {
                        1 -> nx
                        nx -> ny
                        else -> nz
                    }
                    val before = if (position > 0) source[index - stride] else source[index]
                    val after = if (position < limit - 1) source[index + stride] else source[index]
                    target[index] = 0.25f * before + 0.5f * source[index] + 0.25f * after
                }
            }
        }
    }

    private fun closeBorders(values: FloatArray, nx: Int, ny: Int, nz: Int) {
        for (k in 0 until nz) {
            for (j in 0 until ny) {
                for (i in 0 until nx) {
                    val border = i == 0 || j == 0 || i == nx - 1 || j == ny - 1 || k == nz - 1
                    if (border) values[(k * ny + j) * nx + i] = FLOOR_DBZ
                }
            }
        }
    }

    private class Sampler(private val layers: List<SweepLayer>) {

        private val elevations = FloatArray(layers.size) { layers[it].elevationDegrees }

        fun sample(azimuthDegrees: Float, rangeMeters: Float, elevationDegrees: Float): Float {
            val last = layers.size - 1
            if (elevationDegrees > elevations[last] + HALF_BEAM_DEGREES) return FLOOR_DBZ
            if (elevationDegrees <= elevations[0]) return value(0, azimuthDegrees, rangeMeters)
            if (elevationDegrees >= elevations[last]) {
                return value(last, azimuthDegrees, rangeMeters)
            }

            var lower = 0
            while (lower + 1 < last && elevations[lower + 1] <= elevationDegrees) lower++

            val t = (elevationDegrees - elevations[lower]) /
                    (elevations[lower + 1] - elevations[lower])
            val a = value(lower, azimuthDegrees, rangeMeters)
            val b = value(lower + 1, azimuthDegrees, rangeMeters)
            return a + (b - a) * t
        }

        private fun value(layer: Int, azimuthDegrees: Float, rangeMeters: Float): Float {
            val sweep = layers[layer].sweep
            val gate = ((rangeMeters - sweep.firstGateMeters) / sweep.gateSpacingMeters).roundToInt()
            if (gate < 0 || gate >= sweep.gateCount) return FLOOR_DBZ

            val radial = nearestRadial(sweep, azimuthDegrees)
            if (radial < 0) return FLOOR_DBZ

            val dbz = sweep.dbzAt(radial, gate)
            return if (dbz.isNaN()) FLOOR_DBZ else max(dbz, FLOOR_DBZ)
        }

        private fun nearestRadial(sweep: RadarSweep, azimuthDegrees: Float): Int {
            val azimuths = sweep.azimuthDegrees
            val count = azimuths.size
            if (count == 0) return -1

            var low = 0
            var high = count
            while (low < high) {
                val middle = (low + high) ushr 1
                if (azimuths[middle] < azimuthDegrees) low = middle + 1 else high = middle
            }

            val after = low % count
            val before = (low - 1 + count) % count
            val afterGap = circularGap(azimuths[after], azimuthDegrees)
            val beforeGap = circularGap(azimuths[before], azimuthDegrees)
            val best = if (afterGap <= beforeGap) after else before
            val gap = minOf(afterGap, beforeGap)

            return if (gap > sweep.azimuthSpacingDegrees * 1.5f) -1 else best
        }

        private fun circularGap(a: Float, b: Float): Float {
            val difference = abs(a - b) % 360f
            return if (difference > 180f) 360f - difference else difference
        }
    }
}

class TriangleList {

    var data = FloatArray(9 * 4096)
        private set
    var heights = FloatArray(4096)
        private set
    var count = 0
        private set

    fun add(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        height: Float
    ) {
        if (count == heights.size) {
            data = data.copyOf(data.size * 2)
            heights = heights.copyOf(heights.size * 2)
        }
        val base = count * 9
        data[base] = x0
        data[base + 1] = y0
        data[base + 2] = z0
        data[base + 3] = x1
        data[base + 4] = y1
        data[base + 5] = z1
        data[base + 6] = x2
        data[base + 7] = y2
        data[base + 8] = z2
        heights[count] = height
        count++
    }
}

object Isosurface {

    private val cornerOffsets = arrayOf(
        intArrayOf(0, 0, 0), intArrayOf(1, 0, 0), intArrayOf(1, 1, 0), intArrayOf(0, 1, 0),
        intArrayOf(0, 0, 1), intArrayOf(1, 0, 1), intArrayOf(1, 1, 1), intArrayOf(0, 1, 1)
    )

    private val tetrahedra = arrayOf(
        intArrayOf(0, 1, 2, 6),
        intArrayOf(0, 1, 5, 6),
        intArrayOf(0, 3, 2, 6),
        intArrayOf(0, 3, 7, 6),
        intArrayOf(0, 4, 5, 6),
        intArrayOf(0, 4, 7, 6)
    )

    fun extract(field: TowerField, level: Float, maximumTriangles: Int): TriangleList? {
        val result = TriangleList()
        val nx = field.nx
        val ny = field.ny
        val nz = field.nz
        val values = field.values
        val layerSize = nx * ny

        val corner = IntArray(8)
        val tet = IntArray(4)
        val inside = IntArray(4)
        val outside = IntArray(4)
        val points = FloatArray(12)

        for (k in 0 until nz - 1) {
            for (j in 0 until ny - 1) {
                for (i in 0 until nx - 1) {
                    var anyInside = false
                    var anyOutside = false
                    for (c in 0 until 8) {
                        val offset = cornerOffsets[c]
                        val index = ((k + offset[2]) * ny + (j + offset[1])) * nx + (i + offset[0])
                        corner[c] = index
                        if (values[index] >= level) anyInside = true else anyOutside = true
                    }
                    if (!anyInside || !anyOutside) continue

                    for (t in tetrahedra) {
                        var insideCount = 0
                        var outsideCount = 0
                        for (v in 0 until 4) {
                            tet[v] = corner[t[v]]
                            if (values[tet[v]] >= level) {
                                inside[insideCount++] = tet[v]
                            } else {
                                outside[outsideCount++] = tet[v]
                            }
                        }
                        if (insideCount == 0 || outsideCount == 0) continue

                        val height =
                            (tet[0] / layerSize + tet[1] / layerSize + tet[2] / layerSize + tet[3] / layerSize) *
                                    0.25f * field.levelMeters

                        if (insideCount == 1 || outsideCount == 1) {
                            val lone = if (insideCount == 1) inside[0] else outside[0]
                            val others = if (insideCount == 1) outside else inside
                            for (n in 0 until 3) {
                                crossing(field, level, lone, others[n], points, n * 3)
                            }
                            emit(field, points, 0, 1, 2, inside, insideCount, outside, outsideCount, height, result)
                        } else {
                            crossing(field, level, inside[0], outside[0], points, 0)
                            crossing(field, level, inside[0], outside[1], points, 3)
                            crossing(field, level, inside[1], outside[1], points, 6)
                            crossing(field, level, inside[1], outside[0], points, 9)
                            emit(field, points, 0, 1, 2, inside, insideCount, outside, outsideCount, height, result)
                            emit(field, points, 0, 2, 3, inside, insideCount, outside, outsideCount, height, result)
                        }

                        if (result.count > maximumTriangles) return null
                    }
                }
            }
        }
        return result
    }

    private fun crossing(
        field: TowerField,
        level: Float,
        a: Int,
        b: Int,
        out: FloatArray,
        offset: Int
    ) {
        val va = field.values[a]
        val vb = field.values[b]
        val t = if (vb == va) 0.5f else ((level - va) / (vb - va)).coerceIn(0f, 1f)
        for (axis in 0 until 3) {
            val pa = field.positions[a * 3 + axis]
            val pb = field.positions[b * 3 + axis]
            out[offset + axis] = pa + (pb - pa) * t
        }
    }

    private fun emit(
        field: TowerField,
        points: FloatArray,
        p0: Int,
        p1: Int,
        p2: Int,
        inside: IntArray,
        insideCount: Int,
        outside: IntArray,
        outsideCount: Int,
        height: Float,
        out: TriangleList
    ) {
        val ax = points[p0 * 3]
        val ay = points[p0 * 3 + 1]
        val az = points[p0 * 3 + 2]
        var bx = points[p1 * 3]
        var by = points[p1 * 3 + 1]
        var bz = points[p1 * 3 + 2]
        var cx = points[p2 * 3]
        var cy = points[p2 * 3 + 1]
        var cz = points[p2 * 3 + 2]

        val ux = bx - ax
        val uy = by - ay
        val uz = bz - az
        val vx = cx - ax
        val vy = cy - ay
        val vz = cz - az
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx
        if (nx * nx + ny * ny + nz * nz < 1e-4f) return

        var dx = 0f
        var dy = 0f
        var dz = 0f
        for (n in 0 until outsideCount) {
            dx += field.positions[outside[n] * 3] / outsideCount
            dy += field.positions[outside[n] * 3 + 1] / outsideCount
            dz += field.positions[outside[n] * 3 + 2] / outsideCount
        }
        for (n in 0 until insideCount) {
            dx -= field.positions[inside[n] * 3] / insideCount
            dy -= field.positions[inside[n] * 3 + 1] / insideCount
            dz -= field.positions[inside[n] * 3 + 2] / insideCount
        }

        if (nx * dx + ny * dy + nz * dz < 0f) {
            val sx = bx
            val sy = by
            val sz = bz
            bx = cx
            by = cy
            bz = cz
            cx = sx
            cy = sy
            cz = sz
        }

        out.add(ax, ay, az, bx, by, bz, cx, cy, cz, height)
    }
}