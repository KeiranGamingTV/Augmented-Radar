package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarVolume
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

data class RadarDisplaySettings(
    val minimumDbz: Float = 5f,
    val maximumRangeMeters: Float = 230_000f,
    /** GPU triangle budget for the whole volume (replaces the old 4,000-point cap). */
    val maximumTriangles: Int = 3_000_000,
    val exclusion: TowerZone? = null
)

/** GPU-ready geometry for one elevation layer and one reflectivity band. */
class RadarMeshChunk(
    val elevationNumber: Int,
    val bandIndex: Int,
    val positions: ByteBuffer,
    val vertexCount: Int,
    val indices: ByteBuffer,
    val indexCount: Int,
    val boundsMin: FloatArray,
    val boundsMax: FloatArray
)

class RadarLayerSummary(
    val elevationNumber: Int,
    val elevationDegrees: Float,
    val lowerElevationDegrees: Float,
    val upperElevationDegrees: Float,
    val cellCount: Int,
    val vertexCount: Int,
    val duplicateElevationNumbers: List<Int>,
    val rendered: Boolean
)

class RadarMeshData(
    val radarId: String,
    val generatedAtMillis: Long,
    val settings: RadarDisplaySettings,
    val chunks: List<RadarMeshChunk>,
    val layers: List<RadarLayerSummary>
) {
    val vertexCount: Int get() = chunks.sumOf { it.vertexCount }
    val triangleCount: Int get() = chunks.sumOf { it.indexCount } / 3
    val omittedElevationNumbers: List<Int>
        get() = layers.filter { !it.rendered }.map { it.elevationNumber }
}

/**
 * CPU-only conversion of a decoded radar volume into batched triangle meshes.
 *
 * Every gate is a curved cell bounded by its real range interval, its radial's
 * azimuth interval and its layer's elevation interval. Adjacent gates in the
 * same reflectivity band are merged into larger cells (an exact union; no value
 * is changed or interpolated) and walls are only emitted where the neighbouring
 * gate is empty or in a weaker band (the stronger band owns a shared wall). Cell corners lie on a shared lattice
 * (azimuth edge x gate boundary x lower/upper elevation) so neighbouring faces
 * reuse vertices. Output is grouped per (layer, band) so one material instance
 * serves each mesh and layers can be hidden without a rebuild.
 *
 * Safe to call from a background thread; touches no Filament objects.
 */
object RadarMeshBuilder {

    private const val MAX_VERTICES_PER_CHUNK = 65_535
    private const val RANGE_SUBDIVISION_GATES = 32
    private const val MAX_AZIMUTH_SEGMENT_DEGREES = 2f
    private const val ADJACENT_RADIAL_TOLERANCE = 1.5f
    private const val DUPLICATE_RADIAL_TOLERANCE = 0.25f

    fun build(
        volume: RadarVolume,
        settings: RadarDisplaySettings
    ): RadarMeshData {
        val frame = RadarGeometry.SiteFrame(
            latitudeDegrees = volume.radarLatitude,
            antennaHeightMeters = volume.feedhornHeightMeters
        )

        val layers = SweepLayers.build(volume.sweeps)
        val chunks = ArrayList<RadarMeshChunk>()
        val summaries = ArrayList<RadarLayerSummary>()
        var budgetExceeded = false
        var totalTriangles = 0

        for (layer in layers) {
            if (budgetExceeded) {
                summaries += summary(layer, 0, 0, rendered = false)
                continue
            }

            val result = LayerBuilder(layer, frame, settings).build()

            if (totalTriangles + result.triangleCount > settings.maximumTriangles) {
                budgetExceeded = true
                summaries += summary(layer, result.cellCount, result.vertexCount, rendered = false)
                continue
            }

            totalTriangles += result.triangleCount
            chunks += result.chunks
            summaries += summary(layer, result.cellCount, result.vertexCount, rendered = true)
        }

        return RadarMeshData(
            radarId = volume.radarId,
            generatedAtMillis = volume.generatedAtMillis,
            settings = settings,
            chunks = chunks,
            layers = summaries
        )
    }

    private fun summary(
        layer: SweepLayer,
        cells: Int,
        vertices: Int,
        rendered: Boolean
    ) = RadarLayerSummary(
        elevationNumber = layer.elevationNumber,
        elevationDegrees = layer.elevationDegrees,
        lowerElevationDegrees = layer.lowerElevationDegrees,
        upperElevationDegrees = layer.upperElevationDegrees,
        cellCount = cells,
        vertexCount = vertices,
        duplicateElevationNumbers = layer.duplicateElevationNumbers,
        rendered = rendered
    )

    private class LayerResult(
        val chunks: List<RadarMeshChunk>,
        val cellCount: Int,
        val vertexCount: Int
    ) {
        val triangleCount: Int get() = chunks.sumOf { it.indexCount } / 3
    }

    private class LayerBuilder(
        private val layer: SweepLayer,
        private val frame: RadarGeometry.SiteFrame,
        private val settings: RadarDisplaySettings
    ) {
        private val sweep = layer.sweep
        private val radials: IntArray
        private val radialCount: Int
        private val lowEdge: FloatArray
        private val highEdge: FloatArray
        private val adjacentToNext: BooleanArray
        private val gateLimit: Int
        private val bands: IntArray
        private val writers = HashMap<Int, ChunkWriter>()
        private val finished = ArrayList<RadarMeshChunk>()
        private val elevations = doubleArrayOf(
            layer.lowerElevationDegrees.toDouble(),
            layer.upperElevationDegrees.toDouble()
        )
        private var cellCount = 0
        private val azimuthEdgeStride = max(
            1,
            (MAX_AZIMUTH_SEGMENT_DEGREES / sweep.azimuthSpacingDegrees).toInt()
        )

        init {
            val spacing = sweep.azimuthSpacingDegrees
            val kept = ArrayList<Int>(sweep.radialCount)
            for (index in 0 until sweep.radialCount) {
                val previous = kept.lastOrNull()
                if (
                    previous != null &&
                    sweep.azimuthDegrees[index] - sweep.azimuthDegrees[previous] <
                    spacing * DUPLICATE_RADIAL_TOLERANCE
                ) {
                    continue
                }
                kept += index
            }
            if (
                kept.size > 1 &&
                wrapPositive(
                    sweep.azimuthDegrees[kept.first()] - sweep.azimuthDegrees[kept.last()]
                ) < spacing * DUPLICATE_RADIAL_TOLERANCE
            ) {
                kept.removeAt(kept.lastIndex)
            }
            radials = kept.toIntArray()
            radialCount = radials.size

            lowEdge = FloatArray(radialCount)
            highEdge = FloatArray(radialCount)
            adjacentToNext = BooleanArray(radialCount)

            for (i in 0 until radialCount) {
                val azimuth = azimuthOf(i)
                val gapToNext = wrapPositive(azimuthOf((i + 1) % radialCount) - azimuth)
                val gapToPrevious =
                    wrapPositive(azimuth - azimuthOf((i - 1 + radialCount) % radialCount))

                adjacentToNext[i] =
                    radialCount > 1 && gapToNext <= spacing * ADJACENT_RADIAL_TOLERANCE

                highEdge[i] =
                    if (adjacentToNext[i]) azimuth + gapToNext / 2f else azimuth + spacing / 2f

                lowEdge[i] =
                    if (radialCount > 1 && gapToPrevious <= spacing * ADJACENT_RADIAL_TOLERANCE) {
                        azimuth - gapToPrevious / 2f
                    } else {
                        azimuth - spacing / 2f
                    }
            }

            var limit = 0
            while (
                limit < sweep.gateCount &&
                sweep.gateCenterRangeMeters(limit) <= settings.maximumRangeMeters
            ) {
                limit++
            }
            gateLimit = limit

            bands = IntArray(radialCount * max(gateLimit, 1)) { -1 }
            val zone = settings.exclusion
            val cosElevation = cos(Math.toRadians(sweep.elevationDegrees.toDouble())).toFloat()
            for (i in 0 until radialCount) {
                val azimuthRadians = Math.toRadians(sweep.azimuthDegrees[radials[i]].toDouble())
                val sinAzimuth = sin(azimuthRadians).toFloat()
                val cosAzimuth = cos(azimuthRadians).toFloat()
                for (gate in 0 until gateLimit) {
                    val dbz = sweep.dbzAt(radials[i], gate)
                    if (dbz.isNaN() || dbz < settings.minimumDbz) continue
                    if (zone != null) {
                        val ground = sweep.gateCenterRangeMeters(gate) * cosElevation
                        if (zone.contains(ground * sinAzimuth, ground * cosAzimuth)) continue
                    }
                    val band = ReflectivityPalette.bandIndex(dbz)
                    if (band > 0 && ReflectivityPalette.bands[band].volumeOpacity > 0f) {
                        bands[i * gateLimit + gate] = band
                    }
                }
            }
        }

        private fun azimuthOf(radialIndex: Int): Float = sweep.azimuthDegrees[radials[radialIndex]]

        fun build(): LayerResult {
            if (radialCount == 0 || gateLimit == 0) return LayerResult(emptyList(), 0, 0)

            val visited = BooleanArray(bands.size)

            for (radial in 0 until radialCount) {
                var gate = 0
                while (gate < gateLimit) {
                    val index = radial * gateLimit + gate
                    val band = bands[index]
                    if (band < 0 || visited[index]) {
                        gate++
                        continue
                    }

                    var gateEnd = gate + 1
                    while (
                        gateEnd < gateLimit &&
                        bands[radial * gateLimit + gateEnd] == band &&
                        !visited[radial * gateLimit + gateEnd]
                    ) {
                        gateEnd++
                    }

                    var radialEnd = radial
                    while (
                        radialEnd + 1 < radialCount &&
                        adjacentToNext[radialEnd] &&
                        rowMatches(radialEnd + 1, gate, gateEnd, band, visited)
                    ) {
                        radialEnd++
                    }

                    for (r in radial..radialEnd) {
                        for (g in gate until gateEnd) {
                            visited[r * gateLimit + g] = true
                        }
                    }

                    emitCell(radial, radialEnd, gate, gateEnd, band)
                    cellCount++
                    gate = gateEnd
                }
            }

            writers.values.forEach { it.flush() }
            return LayerResult(finished, cellCount, finished.sumOf { it.vertexCount })
        }

        private fun rowMatches(
            radial: Int,
            gateStart: Int,
            gateEnd: Int,
            band: Int,
            visited: BooleanArray
        ): Boolean {
            val base = radial * gateLimit
            for (g in gateStart until gateEnd) {
                if (bands[base + g] != band || visited[base + g]) return false
            }
            return true
        }

        private fun bandAt(radial: Int, gate: Int): Int =
            if (gate < 0 || gate >= gateLimit) -1 else bands[radial * gateLimit + gate]

        private fun lowEdgeId(radial: Int): Int {
            val previous = (radial - 1 + radialCount) % radialCount
            return if (adjacentToNext[previous]) previous * 2 + 1 else radial * 2
        }

        private fun highEdgeId(radial: Int): Int = radial * 2 + 1

        private fun edgeAzimuth(edgeId: Int): Double =
            if (edgeId % 2 == 0) lowEdge[edgeId / 2].toDouble() else highEdge[edgeId / 2].toDouble()

        private fun edgeIds(radialStart: Int, radialEnd: Int): IntArray {
            val ids = ArrayList<Int>(radialEnd - radialStart + 2)
            ids += lowEdgeId(radialStart)
            for (r in radialStart..radialEnd) {
                if (r == radialEnd || (r + 1) % azimuthEdgeStride == 0) ids += highEdgeId(r)
            }
            return ids.toIntArray()
        }

        private fun gateBoundaries(gateStart: Int, gateEnd: Int): IntArray {
            val values = ArrayList<Int>()
            values += gateStart
            var next = (gateStart / RANGE_SUBDIVISION_GATES + 1) * RANGE_SUBDIVISION_GATES
            while (next < gateEnd) {
                values += next
                next += RANGE_SUBDIVISION_GATES
            }
            values += gateEnd
            return values.toIntArray()
        }

        private fun rangeAtBoundary(boundary: Int): Double =
            max(
                0.0,
                sweep.firstGateMeters + (boundary - 0.5) * sweep.gateSpacingMeters.toDouble()
            )

        private fun emitCell(
            radialStart: Int,
            radialEnd: Int,
            gateStart: Int,
            gateEnd: Int,
            band: Int
        ) {
            val writer = writers.getOrPut(band) { ChunkWriter(band) }
            val edges = edgeIds(radialStart, radialEnd)
            val gates = gateBoundaries(gateStart, gateEnd)

            writer.surface(edges, gates, level = 1)
            writer.surface(edges, gates, level = 0)

            exposedRuns(radialStart, radialEnd) { bandAt(it, gateStart - 1) < band }
                .forEach { run -> writer.rangeWall(edgeIds(run[0], run[1]), gateStart) }

            exposedRuns(radialStart, radialEnd) { bandAt(it, gateEnd) < band }
                .forEach { run -> writer.rangeWall(edgeIds(run[0], run[1]), gateEnd) }

            val previousRadial = (radialStart - 1 + radialCount) % radialCount
            val hasPrevious = adjacentToNext[previousRadial]
            exposedRuns(gateStart, gateEnd - 1) {
                !hasPrevious || bandAt(previousRadial, it) < band
            }.forEach { run ->
                writer.azimuthWall(lowEdgeId(radialStart), gateBoundaries(run[0], run[1] + 1))
            }

            val nextRadial = (radialEnd + 1) % radialCount
            val hasNext = adjacentToNext[radialEnd]
            exposedRuns(gateStart, gateEnd - 1) {
                !hasNext || bandAt(nextRadial, it) < band
            }.forEach { run ->
                writer.azimuthWall(highEdgeId(radialEnd), gateBoundaries(run[0], run[1] + 1))
            }
        }

        private inline fun exposedRuns(
            first: Int,
            last: Int,
            exposed: (Int) -> Boolean
        ): List<IntArray> {
            val runs = ArrayList<IntArray>(2)
            var start = -1
            for (i in first..last) {
                if (exposed(i)) {
                    if (start < 0) start = i
                } else if (start >= 0) {
                    runs += intArrayOf(start, i - 1)
                    start = -1
                }
            }
            if (start >= 0) runs += intArrayOf(start, last)
            return runs
        }

        private inner class ChunkWriter(private val band: Int) {
            private var positions = FloatArray(3 * 8192)
            private var indices = ShortArray(6 * 8192)
            private var vertexCount = 0
            private var indexCount = 0
            private val lattice = LongIntMap()
            private val scratch = FloatArray(3)
            private val boundsMin = FloatArray(3)
            private val boundsMax = FloatArray(3)

            init {
                reset()
            }

            fun surface(edges: IntArray, gates: IntArray, level: Int) {
                ensureRoom(edges.size * gates.size, (edges.size - 1) * (gates.size - 1) * 6)
                for (j in 0 until gates.size - 1) {
                    for (i in 0 until edges.size - 1) {
                        quad(
                            vertex(edges[i], gates[j], level),
                            vertex(edges[i + 1], gates[j], level),
                            vertex(edges[i], gates[j + 1], level),
                            vertex(edges[i + 1], gates[j + 1], level)
                        )
                    }
                }
            }

            fun rangeWall(edges: IntArray, gate: Int) {
                ensureRoom(edges.size * 2, (edges.size - 1) * 6)
                for (i in 0 until edges.size - 1) {
                    quad(
                        vertex(edges[i], gate, 0),
                        vertex(edges[i + 1], gate, 0),
                        vertex(edges[i], gate, 1),
                        vertex(edges[i + 1], gate, 1)
                    )
                }
            }

            fun azimuthWall(edge: Int, gates: IntArray) {
                ensureRoom(gates.size * 2, (gates.size - 1) * 6)
                for (j in 0 until gates.size - 1) {
                    quad(
                        vertex(edge, gates[j], 0),
                        vertex(edge, gates[j + 1], 0),
                        vertex(edge, gates[j], 1),
                        vertex(edge, gates[j + 1], 1)
                    )
                }
            }

            private fun quad(a: Int, b: Int, c: Int, d: Int) {
                indices[indexCount++] = a.toShort()
                indices[indexCount++] = c.toShort()
                indices[indexCount++] = b.toShort()
                indices[indexCount++] = b.toShort()
                indices[indexCount++] = c.toShort()
                indices[indexCount++] = d.toShort()
            }

            private fun ensureRoom(maxNewVertices: Int, newIndices: Int) {
                if (vertexCount + maxNewVertices > MAX_VERTICES_PER_CHUNK) flush()

                val neededPositions = (vertexCount + maxNewVertices) * 3
                if (neededPositions > positions.size) {
                    positions = positions.copyOf(max(neededPositions, positions.size * 2))
                }
                val neededIndices = indexCount + newIndices
                if (neededIndices > indices.size) {
                    indices = indices.copyOf(max(neededIndices, indices.size * 2))
                }
            }

            private fun vertex(edgeId: Int, gateBoundary: Int, level: Int): Int {
                val key =
                    (edgeId.toLong() shl 33) or (gateBoundary.toLong() shl 1) or level.toLong()
                val existing = lattice.get(key)
                if (existing >= 0) return existing

                frame.toScene(
                    rangeAtBoundary(gateBoundary),
                    edgeAzimuth(edgeId),
                    elevations[level],
                    scratch,
                    0
                )

                val offset = vertexCount * 3
                for (k in 0 until 3) {
                    val value = scratch[k]
                    positions[offset + k] = value
                    if (value < boundsMin[k]) boundsMin[k] = value
                    if (value > boundsMax[k]) boundsMax[k] = value
                }
                lattice.put(key, vertexCount)
                return vertexCount++
            }

            fun flush() {
                if (vertexCount > 0 && indexCount > 0) {
                    val positionBuffer = ByteBuffer
                        .allocateDirect(vertexCount * 3 * 4)
                        .order(ByteOrder.nativeOrder())
                    positionBuffer.asFloatBuffer().put(positions, 0, vertexCount * 3)

                    val indexBuffer = ByteBuffer
                        .allocateDirect(indexCount * 2)
                        .order(ByteOrder.nativeOrder())
                    indexBuffer.asShortBuffer().put(indices, 0, indexCount)

                    finished += RadarMeshChunk(
                        elevationNumber = layer.elevationNumber,
                        bandIndex = band,
                        positions = positionBuffer,
                        vertexCount = vertexCount,
                        indices = indexBuffer,
                        indexCount = indexCount,
                        boundsMin = boundsMin.copyOf(),
                        boundsMax = boundsMax.copyOf()
                    )
                }
                reset()
            }

            private fun reset() {
                vertexCount = 0
                indexCount = 0
                lattice.clear()
                boundsMin.fill(Float.MAX_VALUE)
                boundsMax.fill(-Float.MAX_VALUE)
            }
        }

        private fun wrapPositive(degrees: Float): Float {
            var value = degrees % 360f
            if (value < 0f) value += 360f
            return value
        }
    }

    /** Minimal open-addressing Long -> Int map (non-negative values) that avoids boxing. */
    private class LongIntMap {
        private var keys = LongArray(1 shl 14)
        private var values = IntArray(1 shl 14)
        private var used = BooleanArray(1 shl 14)
        private var size = 0

        fun get(key: Long): Int {
            var slot = slot(key, keys.size)
            while (used[slot]) {
                if (keys[slot] == key) return values[slot]
                slot = (slot + 1) and (keys.size - 1)
            }
            return -1
        }

        fun put(key: Long, value: Int) {
            if ((size + 1) * 2 > keys.size) grow()
            var slot = slot(key, keys.size)
            while (used[slot]) {
                if (keys[slot] == key) {
                    values[slot] = value
                    return
                }
                slot = (slot + 1) and (keys.size - 1)
            }
            used[slot] = true
            keys[slot] = key
            values[slot] = value
            size++
        }

        fun clear() {
            used.fill(false)
            size = 0
        }

        private fun grow() {
            val oldKeys = keys
            val oldValues = values
            val oldUsed = used
            keys = LongArray(oldKeys.size * 2)
            values = IntArray(oldKeys.size * 2)
            used = BooleanArray(oldKeys.size * 2)
            size = 0
            for (i in oldKeys.indices) {
                if (oldUsed[i]) put(oldKeys[i], oldValues[i])
            }
        }

        private fun slot(key: Long, capacity: Int): Int {
            var h = key * -0x61c8864680b583ebL
            h = h xor (h ushr 32)
            return h.toInt() and (capacity - 1)
        }
    }
}