package com.keiranhaas.threedradarcamera.ar

import androidx.annotation.MainThread
import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.VertexBuffer
import com.keiranhaas.threedradarcamera.radar.RadarMeshChunk
import com.keiranhaas.threedradarcamera.radar.RadarMeshData
import com.keiranhaas.threedradarcamera.radar.ReflectivityPalette
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.node.MeshNode
import io.github.sceneview.node.Node
import kotlinx.coroutines.yield
import java.nio.ByteBuffer

class RadarMeshRenderer(
    private val engine: Engine,
    private val materialLoader: MaterialLoader
) {

    val root: Node = Node(engine).apply {
        isTouchable = false
        isHittable = false
    }

    private val bandMaterials: List<MaterialInstance?> =
        ReflectivityPalette.bands.mapIndexed { index, band ->
            if (index == 0 || band.volumeOpacity <= 0f) {
                null
            } else {
                materialLoader.createUnlitColorInstance(band.volumeColor)
            }
        }

    private var layerNodes: Map<Int, Node> = emptyMap()
    private val pendingNodes = mutableListOf<Node>()
    private var hiddenElevations: Set<Int> = emptySet()
    private var disposed = false

    var displayedMesh: RadarMeshData? = null
        private set

    @MainThread
    suspend fun show(meshData: RadarMeshData, chunksPerFrame: Int = 6) {
        if (disposed) return
        destroyPending()

        val newLayers = LinkedHashMap<Int, Node>()
        var uploadedSinceYield = 0

        try {
            for (chunk in meshData.chunks) {
                val material = bandMaterials.getOrNull(chunk.bandIndex) ?: continue
                if (chunk.vertexCount == 0 || chunk.indexCount == 0) continue

                val layer = newLayers.getOrPut(chunk.elevationNumber) {
                    Node(engine).apply {
                        isTouchable = false
                        isHittable = false
                        isVisible = chunk.elevationNumber !in hiddenElevations
                    }.also { pendingNodes += it }
                }

                val meshNode = createMeshNode(chunk, material)
                pendingNodes += meshNode
                layer.addChildNode(meshNode)

                uploadedSinceYield++
                if (uploadedSinceYield >= chunksPerFrame) {
                    uploadedSinceYield = 0
                    yield()
                    if (disposed) return
                }
            }
        } catch (throwable: Throwable) {
            if (!disposed) destroyPending()
            throw throwable
        }

        if (disposed) return

        val oldLayers = layerNodes
        layerNodes = newLayers
        pendingNodes.clear()

        newLayers.values.forEach { root.addChildNode(it) }
        oldLayers.values.forEach { destroyLayer(it) }
        displayedMesh = meshData
    }

    @MainThread
    fun clear() {
        destroyPending()
        layerNodes.values.forEach { destroyLayer(it) }
        layerNodes = emptyMap()
        displayedMesh = null
    }

    @MainThread
    fun setHiddenElevations(elevationNumbers: Set<Int>) {
        hiddenElevations = elevationNumbers
        layerNodes.forEach { (elevationNumber, node) ->
            node.isVisible = elevationNumber !in elevationNumbers
        }
    }

    @MainThread
    fun dispose() {
        if (disposed) return
        disposed = true
        destroyPending()
        layerNodes.values.forEach { destroyLayer(it) }
        layerNodes = emptyMap()
        root.parent = null
        root.destroy()
        bandMaterials.forEach { material ->
            if (material != null) {
                runCatching { materialLoader.destroyMaterialInstance(material) }
            }
        }
        displayedMesh = null
    }

    private fun createMeshNode(
        chunk: RadarMeshChunk,
        material: MaterialInstance
    ): MeshNode {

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

        vertexBuffer.setBufferAt(
            engine,
            0,
            uploadView(chunk.positions, chunk.vertexCount * 12)
        )
        indexBuffer.setBuffer(
            engine,
            uploadView(chunk.indices, chunk.indexCount * 2)
        )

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

        val priority = (chunk.bandIndex - 1).coerceIn(0, 6) + 1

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

    private fun destroyLayer(layer: Node) {
        layer.parent = null
        if (!layer.isDestroyed) layer.destroy()
    }

    private fun destroyPending() {
        val nodes = pendingNodes.toList()
        pendingNodes.clear()
        nodes.forEach { node ->
            if (!node.isDestroyed) {
                node.parent = null
                node.destroy()
            }
        }
    }
}