package com.keiranhaas.threedradarcamera.ar

import android.os.SystemClock
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.TrackingState
import com.keiranhaas.threedradarcamera.model.RadarVolume
import com.keiranhaas.threedradarcamera.radar.RadarDisplaySettings
import com.keiranhaas.threedradarcamera.radar.RadarMeshBuilder
import com.keiranhaas.threedradarcamera.radar.RadarMeshData
import com.keiranhaas.threedradarcamera.radar.StormTowerBuilder
import com.keiranhaas.threedradarcamera.radar.TowerZone
import io.github.sceneview.ar.ARSceneScope
import io.github.sceneview.ar.ARSceneView
import io.github.sceneview.ar.createARCameraNode
import io.github.sceneview.ar.rememberARCameraNode
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMaterialLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import io.github.sceneview.ar.rememberARCameraStream

data class RadarMeshStatus(
    val building: Boolean = false,
    val mesh: RadarMeshData? = null,
    val buildMillis: Long = 0L,
    val error: String? = null
)

private const val CAMERA_NEAR_METERS = 0.25f
private const val CAMERA_FAR_METERS = 700_000f
private const val SYNTHETIC_ANCHOR_BELOW_CAMERA_METERS = 1.5
private const val STATUS_INTERVAL_MS = 1_000L

@Composable
fun RadarScene(
    modifier: Modifier = Modifier,
    radarVolume: RadarVolume?,
    minimumDbz: Float = 5f,
    maximumRangeMeters: Float = 230_000f,
    maximumTriangles: Int = 3_000_000,
    hiddenElevations: Set<Int> = emptySet(),
    depthOcclusionEnabled: Boolean = true,
    onGeospatialStatusChanged: (String) -> Unit = {},
    onMeshStatusChanged: (RadarMeshStatus) -> Unit = {},
    onDepthSupportChanged: (Boolean) -> Unit = {},
    onUserPoseChanged: (UserPose) -> Unit = {},
    headingOffsetDegrees: Float = 0f,
    towerZone: TowerZone? = null,
    towersEnabled: Boolean = false,
    coresEnabled: Boolean = true,
    onTowerStatusChanged: (String) -> Unit = {}
) {
    val engine = rememberEngine()
    val materialLoader = rememberMaterialLoader(engine)
    val cameraNode = rememberARCameraNode(engine) {
        createARCameraNode(engine).apply {
            near = CAMERA_NEAR_METERS
            far = CAMERA_FAR_METERS
        }
    }

    val renderer = remember(engine, materialLoader) {
        RadarMeshRenderer(engine, materialLoader)
    }
    DisposableEffect(renderer) {
        onDispose { renderer.dispose() }
    }

    val towerRenderer = remember(engine, materialLoader) {
        StormTowerRenderer(engine, materialLoader)
    }
    DisposableEffect(towerRenderer) {
        onDispose { towerRenderer.dispose() }
    }

    val geospatialStatus by rememberUpdatedState(onGeospatialStatusChanged)
    val meshStatus by rememberUpdatedState(onMeshStatusChanged)
    val depthSupport by rememberUpdatedState(onDepthSupportChanged)
    val userPoseChanged by rememberUpdatedState(onUserPoseChanged)
    val towerStatus by rememberUpdatedState(onTowerStatusChanged)
    val poseSmoother = remember { PoseSmoother() }
    val headingOffset by rememberUpdatedState(headingOffsetDegrees)

    var depthSupported by remember { mutableStateOf(false) }

    val cameraStream = rememberARCameraStream(materialLoader)
    SideEffect {
        cameraStream.isDepthOcclusionEnabled = depthOcclusionEnabled && depthSupported
    }
    val statusThrottle = remember { StatusThrottle() }

    var towersBuilt by remember { mutableStateOf(false) }

    val settings = remember(minimumDbz, maximumRangeMeters, maximumTriangles, towersEnabled, towerZone, towersBuilt) {
        RadarDisplaySettings(
            minimumDbz = minimumDbz,
            maximumRangeMeters = maximumRangeMeters,
            maximumTriangles = maximumTriangles,
            exclusion = if (towersEnabled && towersBuilt) towerZone else null
        )
    }

    LaunchedEffect(radarVolume, settings) {
        val volume = radarVolume
        if (volume == null) {
            renderer.clear()
            meshStatus(RadarMeshStatus())
            return@LaunchedEffect
        }

        delay(250)
        meshStatus(RadarMeshStatus(building = true, mesh = renderer.displayedMesh))

        try {
            val started = SystemClock.elapsedRealtime()
            val mesh = withContext(Dispatchers.Default) {
                RadarMeshBuilder.build(volume, settings)
            }
            val buildMillis = SystemClock.elapsedRealtime() - started
            renderer.show(mesh)
            meshStatus(RadarMeshStatus(mesh = mesh, buildMillis = buildMillis))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (exception: Exception) {
            meshStatus(
                RadarMeshStatus(
                    mesh = renderer.displayedMesh,
                    error = exception.message ?: exception.javaClass.simpleName
                )
            )
        }
    }

    LaunchedEffect(radarVolume, towerZone, towersEnabled, coresEnabled) {
        val volume = radarVolume
        val zone = towerZone
        if (volume == null || zone == null || !towersEnabled) {
            towersBuilt = false
            towerRenderer.clear()
            towerStatus(
                if (towersEnabled) "Storm towers: waiting for a storm" else "Storm towers: off"
            )
            return@LaunchedEffect
        }

        delay(250)

        try {
            val started = SystemClock.elapsedRealtime()
            val mesh = withContext(Dispatchers.Default) {
                StormTowerBuilder.build(volume, zone, coresEnabled)
            }
            val millis = SystemClock.elapsedRealtime() - started

            if (mesh == null) {
                towersBuilt = false
                towerRenderer.clear()
                towerStatus("Storm towers: too detailed to draw here")
            } else {
                towerRenderer.show(mesh)
                towersBuilt = mesh.triangleCount > 0
                towerStatus(
                    if (mesh.triangleCount == 0) {
                        "Storm towers: no echoes of 30 dBZ or more in the storm area"
                    } else {
                        "Storm towers: %,d triangles (%,d core) • %d km grid • %d ms".format(
                            mesh.triangleCount,
                            mesh.coreTriangles,
                            mesh.step,
                            millis
                        )
                    }
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (exception: Exception) {
            towersBuilt = false
            towerStatus(
                "Storm towers error: " + (exception.message ?: exception.javaClass.simpleName)
            )
        }
    }

    SideEffect {
        renderer.setHiddenElevations(hiddenElevations)
    }

    var geospatialAnchor by remember(
        radarVolume?.radarId,
        radarVolume?.anchorAltitudeMeters,
        radarVolume?.takeIf { it.isSynthetic }?.generatedAtMillis ?: 0L,
        headingOffsetDegrees
    ) {
        mutableStateOf<Anchor?>(null)
    }

    DisposableEffect(geospatialAnchor) {
        val anchor = geospatialAnchor
        onDispose { anchor?.detach() }
    }

    ARSceneView(
        modifier = modifier.fillMaxSize(),
        engine = engine,
        materialLoader = materialLoader,
        cameraStream = cameraStream,
        cameraNode = cameraNode,
        planeRenderer = false,
        sessionConfiguration = { session, config ->
            val geospatial = session.isGeospatialModeSupported(Config.GeospatialMode.ENABLED)
            config.geospatialMode =
                if (geospatial) Config.GeospatialMode.ENABLED else Config.GeospatialMode.DISABLED

            val depth = session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
            config.depthMode =
                if (depth) Config.DepthMode.AUTOMATIC else Config.DepthMode.DISABLED
            depthSupported = depth
            depthSupport(depth)

            config.planeFindingMode = Config.PlaneFindingMode.DISABLED
            config.instantPlacementMode = Config.InstantPlacementMode.DISABLED
            config.lightEstimationMode = Config.LightEstimationMode.DISABLED

            if (!geospatial) {
                statusThrottle.force("Geospatial AR is not supported on this device", geospatialStatus)
            }
        },
        onSessionUpdated = { session, _ ->
            val earth = session.earth ?: return@ARSceneView

            if (earth.trackingState != TrackingState.TRACKING) {
                statusThrottle.post(
                    "Waiting for Earth tracking (${earth.earthState.name.lowercase()})…",
                    geospatialStatus
                )
                return@ARSceneView
            }

            val pose = earth.cameraGeospatialPose
            poseSmoother.update(pose)?.let { userPoseChanged(it) }

            val volume = radarVolume ?: return@ARSceneView
            val accuracy = "±%d m, heading ±%.1f°".format(
                pose.horizontalAccuracy.roundToInt(),
                pose.orientationYawAccuracy
            )

            val existing = geospatialAnchor
            if (existing != null) {
                val state = if (existing.trackingState == TrackingState.TRACKING) {
                    "Radar ${volume.radarId} anchored"
                } else {
                    "Radar anchor ${existing.trackingState.name.lowercase()}"
                }
                statusThrottle.post("$state · $accuracy", geospatialStatus)
                return@ARSceneView
            }

            val altitude = if (volume.isSynthetic) {
                pose.altitude - SYNTHETIC_ANCHOR_BELOW_CAMERA_METERS
            } else {
                volume.anchorAltitudeMeters
            }

            try {
                val placed = HeadingCalibration.rotateAboutUser(
                    pose.latitude,
                    pose.longitude,
                    volume.radarLatitude,
                    volume.radarLongitude,
                    headingOffset
                )
                val q = HeadingCalibration.anchorQuaternion(headingOffset)
                geospatialAnchor = earth.createAnchor(
                    placed[0],
                    placed[1],
                    altitude,
                    q[0],
                    q[1],
                    q[2],
                    q[3]
                )
                statusThrottle.force(
                    "Radar ${volume.radarId} anchored at %.4f, %.4f, %.0f m · %s".format(
                        volume.radarLatitude,
                        volume.radarLongitude,
                        altitude,
                        accuracy
                    ),
                    geospatialStatus
                )
            } catch (exception: Exception) {
                statusThrottle.post(
                    "Geospatial anchor failed: " +
                        (exception.message ?: exception.javaClass.simpleName),
                    geospatialStatus
                )
            }
        }
    ) {
        geospatialAnchor?.let { anchor ->
            AnchorNode(anchor = anchor) {
                DisposableEffect(parentNode, renderer) {
                    val anchorNode = parentNode
                    anchorNode.addChildNode(renderer.root)
                    onDispose { anchorNode.removeChildNode(renderer.root) }
                }
                DisposableEffect(parentNode, towerRenderer) {
                    val anchorNode = parentNode
                    anchorNode.addChildNode(towerRenderer.root)
                    onDispose { anchorNode.removeChildNode(towerRenderer.root) }
                }
            }
        }
    }
}

private class StatusThrottle {
    private var last: String? = null
    private var lastMillis = 0L

    fun post(message: String, sink: (String) -> Unit) {
        if (message == last) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastMillis < STATUS_INTERVAL_MS) return
        last = message
        lastMillis = now
        sink(message)
    }

    fun force(message: String, sink: (String) -> Unit) {
        if (message == last) return
        last = message
        lastMillis = SystemClock.elapsedRealtime()
        sink(message)
    }
}