package com.keiranhaas.threedradarcamera.ar

import androidx.annotation.MainThread
import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.VertexBuffer
import com.keiranhaas.threedradarcamera.radar.TowerChunk
import com.keiranhaas.threedradarcamera.radar.TowerMeshData
import com.keiranhaas.threedradarcamera.radar.TowerStyle
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.math.Color
import io.github.sceneview.node.MeshNode
import io.github.sceneview.node.Node
import kotlinx.coroutines.yield
import java.nio.ByteBuffer

class StormTowerRenderer(
    private val engine: Engine,
    private val materialLoader: MaterialLoader
) {

    val root: Node = Node(engine).apply {
        isTouchable = false
        isHittable = false
    }

    private val materials: List<MaterialInstance> =
        (0 until TowerStyle.MATERIAL_COUNT).map { index ->
            val rgba = TowerStyle.rgba(index)
            materialLoader.createUnlitColorInstance(Color(rgba[0], rgba[1], rgba[2], rgba[3]))
        }

    private var shown: Node? = null
    private val pending = mutableListOf<Node>()
    private var disposed = false

    @MainThread
    suspend fun show(mesh: TowerMeshData, chunksPerFrame: Int = 6) {
        if (disposed) return
        destroyPending()

        val group = Node(engine).apply {
            isTouchable = false
            isHittable = false
        }
        pending += group
        var uploaded = 0

        try {
            for (chunk in mesh.chunks) {
                if (chunk.vertexCount == 0 || chunk.indexCount == 0) continue
                val node = createMeshNode(chunk, materials[chunk.materialIndex])
                pending += node
                group.addChildNode(node)

                uploaded++
                if (uploaded >= chunksPerFrame) {
                    uploaded = 0
                    yield()
                    if (disposed) return
                }
            }
        } catch (throwable: Throwable) {
            if (!disposed) destroyPending()
            throw throwable
        }

        if (disposed) return

        val old = shown
        shown = group
        pending.clear()
        root.addChildNode(group)
        if (old != null) destroyGroup(old)
    }

    @MainThread
    fun clear() {
        destroyPending()
        shown?.let { destroyGroup(it) }
        shown = null
    }

    @MainThread
    fun dispose() {
        if (disposed) return
        disposed = true
        destroyPending()
        shown?.let { destroyGroup(it) }
        shown = null
        root.parent = null
        root.destroy()
        materials.forEach { runCatching { materialLoader.destroyMaterialInstance(it) } }
    }

    private fun createMeshNode(chunk: TowerChunk, material: MaterialInstance): MeshNode {

        val vertexBuffer = VertexBuffer.Builder()
            .vertexCount(chunk.vertexCount)
            .bufferCount(1)
            .attribute(
                VertexBuffer.VertexAttribute.POSITION,
                0,
                VertexBuffer.AttributeType.FLOAT3,
                0,
                12
            )
            .build(engine)

        val indexBuffer = IndexBuffer.Builder()
            .indexCount(chunk.indexCount)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(engine)

        vertexBuffer.setBufferAt(engine, 0, uploadView(chunk.positions, chunk.vertexCount * 12))
        indexBuffer.setBuffer(engine, uploadView(chunk.indices, chunk.indexCount * 2))

        val min = chunk.boundsMin
        val max = chunk.boundsMax
        val box = Box(
            (min[0] + max[0]) * 0.5f,
            (min[1] + max[1]) * 0.5f,
            (min[2] + max[2]) * 0.5f,
            ((max[0] - min[0]) * 0.5f).coerceAtLeast(0.5f),
            ((max[1] - min[1]) * 0.5f).coerceAtLeast(0.5f),
            ((max[2] - min[2]) * 0.5f).coerceAtLeast(0.5f)
        )

        val priority = TowerStyle.priority(chunk.materialIndex)

        return MeshNode(
            engine = engine,
            primitiveType = RenderableManager.PrimitiveType.TRIANGLES,
            vertexBuffer = vertexBuffer,
            indexBuffer = indexBuffer,
            boundingBox = box,
            materialInstance = material,
            destroyBuffersOnDispose = true
        ) {
            priority(priority)
            castShadows(false)
            receiveShadows(false)
        }.apply {
            isTouchable = false
            isHittable = false
        }
    }

    private fun uploadView(source: ByteBuffer, byteCount: Int): ByteBuffer {
        val view = source.duplicate()
        view.clear()
        view.limit(byteCount)
        return view
    }

    private fun destroyGroup(group: Node) {
        group.parent = null
        if (!group.isDestroyed) group.destroy()
    }

    private fun destroyPending() {
        val nodes = pending.toList()
        pending.clear()
        nodes.forEach { node ->
            if (!node.isDestroyed) {
                node.parent = null
                node.destroy()
            }
        }
    }
}