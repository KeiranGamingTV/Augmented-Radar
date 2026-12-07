package com.keiranhaas.threedradarcamera.ar

import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.RenderableManager
import com.google.android.filament.VertexBuffer
import com.google.android.filament.VertexBuffer.AttributeType
import com.google.android.filament.VertexBuffer.VertexAttribute.POSITION
import com.google.android.filament.MaterialInstance
import com.google.android.filament.VertexBuffer
import io.github.sceneview.math.Position
import io.github.sceneview.node.MeshNode
import com.keiranhaas.threedradarcamera.model.RadarPoint
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

data class RadarMesh(
    val node: MeshNode,
    val vertexBuffer: VertexBuffer,
    val indexBuffer: IndexBuffer
)

class RadarMeshFactory(
    private val engine: Engine
) {

    data class Bin(
        val min: Float,
        val max: Float,
        val color: Int
    )

    private val bins =
        listOf(
            Bin(5f, 10f, 0xFF8CC8FF.toInt()),
            Bin(10f, 20f, 0xFF2E8BFF.toInt()),
            Bin(20f, 30f, 0xFF39C74A.toInt()),
            Bin(30f, 40f, 0xFFFFE642.toInt()),
            Bin(40f, 50f, 0xFFFF8A24.toInt()),
            Bin(50f, 60f, 0xFFFF2E2E.toInt()),
            Bin(60f, 100f, 0xFFFF4DFF.toInt())
        )

    fun build(
        points: List<RadarPoint>,
        materialInstances: List<MaterialInstance>
    ): List<RadarMesh> {

        val result =
            ArrayList<RadarMesh>()

        for (binIndex in bins.indices) {

            val bin = bins[binIndex]

            val binPoints =
                points.filter {
                    it.reflectivityDbz >= bin.min &&
                            it.reflectivityDbz < bin.max
                }

            if (binPoints.isEmpty()) {
                continue
            }

            val vertices =
                FloatArray(
                    binPoints.size * 3
                )

            for (
                i in binPoints.indices
            ) {

                val point =
                    binPoints[i]

                vertices[i * 3] =
                    point.xMeters

                vertices[i * 3 + 1] =
                    point.yMeters

                vertices[i * 3 + 2] =
                    -point.zMeters
            }

            val indices =
                ShortArray(
                    minOf(
                        binPoints.size,
                        Short.MAX_VALUE.toInt()
                    )
                )

            for (i in indices.indices) {
                indices[i] = i.toShort()
            }

            val vertexBuffer =
                VertexBuffer.Builder()
                    .bufferCount(1)
                    .vertexCount(
                        vertices.size / 3
                    )
                    .attribute(
                        POSITION,
                        0,
                        AttributeType.FLOAT3
                    )
                    .build(engine)

            vertexBuffer.setBufferAt(
                engine,
                0,
                FloatBuffer.wrap(vertices)
            )

            val indexBuffer =
                IndexBuffer.Builder()
                    .indexCount(indices.size)
                    .bufferType(
                        IndexBuffer.Builder.IndexType.USHORT
                    )
                    .build(engine)

            indexBuffer.setBuffer(
                engine,
                ShortBuffer.wrap(indices)
            )

            val node =
                MeshNode(
                    engine = engine,
                    primitiveType =
                        RenderableManager.PrimitiveType.POINTS,
                    vertexBuffer = vertexBuffer,
                    indexBuffer = indexBuffer,
                    materialInstance =
                        materialInstances[binIndex]
                )

            result +=
                RadarMesh(
                    node = node,
                    vertexBuffer =
                        vertexBuffer,
                    indexBuffer =
                        indexBuffer
                )
        }

        return result
    }
}