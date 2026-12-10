package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarVolume
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class TowerChunk(
    val materialIndex: Int,
    val positions: ByteBuffer,
    val vertexCount: Int,
    val indices: ByteBuffer,
    val indexCount: Int,
    val boundsMin: FloatArray,
    val boundsMax: FloatArray
)

class TowerMeshData(
    val radarId: String,
    val generatedAtMillis: Long,
    val chunks: List<TowerChunk>,
    val outerTriangles: Int,
    val coreTriangles: Int,
    val step: Int
) {
    val triangleCount: Int get() = outerTriangles + coreTriangles
}

object TowerStyle {

    const val OUTER_DBZ = 30f
    const val CORE_DBZ = 45f
    const val SHADE_LEVELS = 4
    const val HEIGHT_BINS = 5
    const val OUTER_MATERIALS = HEIGHT_BINS * SHADE_LEVELS
    const val MATERIAL_COUNT = OUTER_MATERIALS + SHADE_LEVELS
    const val OUTER_ALPHA = 0.50f
    const val CORE_ALPHA = 0.92f
    const val OUTER_PRIORITY = 2
    const val CORE_PRIORITY = 7

    private val heightLimitsMeters = floatArrayOf(3_000f, 6_000f, 9_000f, 12_000f)
    private val shadeFactors = floatArrayOf(0.55f, 0.72f, 0.88f, 1.0f)

    private val outerColors = arrayOf(
        floatArrayOf(0.15f, 0.45f, 1.00f),
        floatArrayOf(0.10f, 0.80f, 0.65f),
        floatArrayOf(0.35f, 0.90f, 0.25f),
        floatArrayOf(1.00f, 0.90f, 0.15f),
        floatArrayOf(1.00f, 0.55f, 0.10f)
    )
    private val coreColor = floatArrayOf(1.00f, 0.12f, 0.10f)

    private val lightX = 0.35f
    private val lightY = 0.85f
    private val lightZ = 0.40f
    private val lightLength = sqrt(lightX * lightX + lightY * lightY + lightZ * lightZ)

    fun heightBin(heightMeters: Float): Int {
        for (bin in heightLimitsMeters.indices) {
            if (heightMeters < heightLimitsMeters[bin]) return bin
        }
        return HEIGHT_BINS - 1
    }

    fun shadeLevel(nx: Float, ny: Float, nz: Float): Int {
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        if (length == 0f) return 0
        val dot = (nx * lightX + ny * lightY + nz * lightZ) / (length * lightLength)
        return (max(0f, dot) * (SHADE_LEVELS - 0.001f)).toInt().coerceIn(0, SHADE_LEVELS - 1)
    }

    fun materialIndex(core: Boolean, heightMeters: Float, shade: Int): Int =
        if (core) OUTER_MATERIALS + shade else heightBin(heightMeters) * SHADE_LEVELS + shade

    fun priority(materialIndex: Int): Int =
        if (materialIndex >= OUTER_MATERIALS) CORE_PRIORITY else OUTER_PRIORITY

    fun rgba(materialIndex: Int): FloatArray {
        val core = materialIndex >= OUTER_MATERIALS
        val shade = shadeFactors[materialIndex % SHADE_LEVELS]
        val base = if (core) coreColor else outerColors[materialIndex / SHADE_LEVELS]
        return floatArrayOf(
            base[0] * shade,
            base[1] * shade,
            base[2] * shade,
            if (core) CORE_ALPHA else OUTER_ALPHA
        )
    }
}

object StormTowerBuilder {

    const val ZONE_HALF_METERS = 40_000f
    const val MAX_TRIANGLES = 250_000
    private const val MAX_STEP = 3
    private const val CLUSTER_RADIUS_METERS = 20_000f
    private const val TRIANGLES_PER_CHUNK = 20_000

    fun zoneFor(index: StormIndex, userLatitude: Double, userLongitude: Double): TowerZone? {
        val nearest = StormMotion.nearestCell(index, userLatitude, userLongitude) ?: return null

        var sumEast = 0.0
        var sumNorth = 0.0
        var count = 0
        for (i in 0 until index.size) {
            val dx = index.eastMeters[i] - nearest[0]
            val dy = index.northMeters[i] - nearest[1]
            if (dx * dx + dy * dy <= CLUSTER_RADIUS_METERS * CLUSTER_RADIUS_METERS) {
                sumEast += index.eastMeters[i]
                sumNorth += index.northMeters[i]
                count++
            }
        }
        if (count == 0) return null

        return TowerZone(
            (sumEast / count).toFloat(),
            (sumNorth / count).toFloat(),
            ZONE_HALF_METERS
        )
    }

    fun build(volume: RadarVolume, zone: TowerZone, includeCores: Boolean): TowerMeshData? {
        for (step in 1..MAX_STEP) {
            val field = TowerFieldBuilder.build(volume, zone, step) ?: return null
            val outer = Isosurface.extract(field, TowerStyle.OUTER_DBZ, MAX_TRIANGLES) ?: continue
            val core = if (includeCores) {
                Isosurface.extract(field, TowerStyle.CORE_DBZ, MAX_TRIANGLES) ?: continue
            } else {
                null
            }
            if (outer.count + (core?.count ?: 0) > MAX_TRIANGLES) continue

            val chunks = ArrayList<TowerChunk>()
            addChunks(chunks, outer, false)
            if (core != null) addChunks(chunks, core, true)

            return TowerMeshData(
                radarId = volume.radarId,
                generatedAtMillis = volume.generatedAtMillis,
                chunks = chunks,
                outerTriangles = outer.count,
                coreTriangles = core?.count ?: 0,
                step = step
            )
        }
        return null
    }

    private fun addChunks(chunks: MutableList<TowerChunk>, list: TriangleList, core: Boolean) {
        if (list.count == 0) return

        val materials = IntArray(list.count)
        for (t in 0 until list.count) {
            val b = t * 9
            val d = list.data
            val ux = d[b + 3] - d[b]
            val uy = d[b + 4] - d[b + 1]
            val uz = d[b + 5] - d[b + 2]
            val vx = d[b + 6] - d[b]
            val vy = d[b + 7] - d[b + 1]
            val vz = d[b + 8] - d[b + 2]
            val shade = TowerStyle.shadeLevel(
                uy * vz - uz * vy,
                uz * vx - ux * vz,
                ux * vy - uy * vx
            )
            materials[t] = TowerStyle.materialIndex(core, list.heights[t], shade)
        }

        val first = if (core) TowerStyle.OUTER_MATERIALS else 0
        val last = if (core) TowerStyle.MATERIAL_COUNT else TowerStyle.OUTER_MATERIALS

        for (material in first until last) {
            var block = IntArray(TRIANGLES_PER_CHUNK)
            var inBlock = 0
            for (t in 0 until list.count) {
                if (materials[t] != material) continue
                block[inBlock++] = t
                if (inBlock == TRIANGLES_PER_CHUNK) {
                    chunks += writeChunk(material, list, block, inBlock)
                    block = IntArray(TRIANGLES_PER_CHUNK)
                    inBlock = 0
                }
            }
            if (inBlock > 0) chunks += writeChunk(material, list, block, inBlock)
        }
    }

    private fun writeChunk(
        material: Int,
        list: TriangleList,
        triangles: IntArray,
        count: Int
    ): TowerChunk {
        val vertexCount = count * 3
        val positions = ByteBuffer.allocateDirect(vertexCount * 12).order(ByteOrder.nativeOrder())
        val indices = ByteBuffer.allocateDirect(vertexCount * 2).order(ByteOrder.nativeOrder())
        val boundsMin = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        val boundsMax = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)

        for (n in 0 until count) {
            val base = triangles[n] * 9
            for (v in 0 until 3) {
                for (axis in 0 until 3) {
                    val value = list.data[base + v * 3 + axis]
                    positions.putFloat(value)
                    boundsMin[axis] = min(boundsMin[axis], value)
                    boundsMax[axis] = max(boundsMax[axis], value)
                }
                indices.putShort((n * 3 + v).toShort())
            }
        }

        positions.rewind()
        indices.rewind()
        return TowerChunk(
            materialIndex = material,
            positions = positions,
            vertexCount = vertexCount,
            indices = indices,
            indexCount = vertexCount,
            boundsMin = boundsMin,
            boundsMax = boundsMax
        )
    }
}