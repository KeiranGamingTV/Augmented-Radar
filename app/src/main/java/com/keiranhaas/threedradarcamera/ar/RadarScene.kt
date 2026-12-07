package com.keiranhaas.threedradarcamera.ar

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.TrackingState
import com.keiranhaas.threedradarcamera.model.RadarPoint
import com.keiranhaas.threedradarcamera.model.RadarVolume
import io.github.sceneview.SphereNode
import io.github.sceneview.ar.ARSceneView
import io.github.sceneview.math.Color
import io.github.sceneview.math.Position
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMaterialLoader

@Composable
fun RadarScene(
    modifier: Modifier = Modifier,
    radarVolume: RadarVolume?,
    onGeospatialStatusChanged: (String) -> Unit = {}
) {

    val engine =
        rememberEngine()

    val materialLoader =
        rememberMaterialLoader(engine)

    /*
     * The anchor is recreated whenever a different radar
     * volume is loaded.
     */
    var geospatialAnchor by remember(
        radarVolume?.radarId,
        radarVolume?.generatedAtMillis
    ) {
        mutableStateOf<Anchor?>(null)
    }

    val weakMaterial =
        remember(materialLoader) {
            materialLoader.createColorInstance(
                Color(
                    0.20f,
                    0.65f,
                    1.00f,
                    0.70f
                ),
                unlit = true
            )
        }

    val lightMaterial =
        remember(materialLoader) {
            materialLoader.createColorInstance(
                Color(
                    0.20f,
                    1.00f,
                    0.30f,
                    0.75f
                ),
                unlit = true
            )
        }

    val moderateMaterial =
        remember(materialLoader) {
            materialLoader.createColorInstance(
                Color(
                    1.00f,
                    0.90f,
                    0.10f,
                    0.80f
                ),
                unlit = true
            )
        }

    val strongMaterial =
        remember(materialLoader) {
            materialLoader.createColorInstance(
                Color(
                    1.00f,
                    0.20f,
                    0.05f,
                    0.90f
                ),
                unlit = true
            )
        }

    /*
     * Phase 3 is still a diagnostic renderer.
     *
     * We deliberately cap the number of rendered points.
     * The production volume renderer arrives in Phase 4/5.
     */
    val renderPoints =
        remember(
            radarVolume?.radarId,
            radarVolume?.generatedAtMillis
        ) {

            val source =
                radarVolume
                    ?.allPoints
                    ?.filter {
                        it.reflectivityDbz >= 5f &&
                            it.rangeMeters <= 230_000f
                    }
                    ?: emptyList()

            if (source.size <= 4_000) {
                source
            } else {

                val stride =
                    (
                        source.size / 4_000
                    ).coerceAtLeast(1)

                source
                    .filterIndexed { index, _ ->
                        index % stride == 0
                    }
                    .take(4_000)
            }
        }

    ARSceneView(
        modifier = modifier.fillMaxSize(),

        planeRenderer = false,

        /*
         * Enable Geospatial positioning.
         */
        sessionConfiguration = { session, config ->

            if (
                session.isGeospatialModeSupported(
                    Config.GeospatialMode.ENABLED
                )
            ) {

                config.geospatialMode =
                    Config.GeospatialMode.ENABLED

            } else {

                config.geospatialMode =
                    Config.GeospatialMode.DISABLED

                onGeospatialStatusChanged(
                    "Geospatial AR is not supported on this device"
                )
            }

            config.depthMode =
                if (
                    session.isDepthModeSupported(
                        Config.DepthMode.AUTOMATIC
                    )
                ) {
                    Config.DepthMode.AUTOMATIC
                } else {
                    Config.DepthMode.DISABLED
                }

            config.instantPlacementMode =
                Config.InstantPlacementMode.DISABLED

            config.lightEstimationMode =
                Config.LightEstimationMode.ENVIRONMENTAL_HDR
        },

        /*
         * ARCore updates this once per frame.
         *
         * We only create the geospatial anchor once.
         * We do NOT put Compose state updates here every
         * frame.
         */
        onSessionUpdated = { session, _ ->

            val volume =
                radarVolume
                    ?: return@ARSceneView

            if (geospatialAnchor != null) {
                return@ARSceneView
            }

            val earth =
                session.earth
                    ?: return@ARSceneView

            if (
                earth.trackingState !=
                TrackingState.TRACKING
            ) {

                onGeospatialStatusChanged(
                    "Waiting for Earth tracking…"
                )

                return@ARSceneView
            }

            try {

                /*
                 * Identity quaternion in EUS.
                 *
                 * +X = East
                 * +Y = Up
                 * +Z = South
                 */
                geospatialAnchor =
                    earth.createAnchor(
                        volume.radarLatitude,
                        volume.radarLongitude,
                        volume.radarAltitudeMeters,
                        0f,
                        0f,
                        0f,
                        1f
                    )

                onGeospatialStatusChanged(
                    "Radar anchored at " +
                        "%.4f, %.4f".format(
                            volume.radarLatitude,
                            volume.radarLongitude
                        )
                )

            } catch (exception: Exception) {

                onGeospatialStatusChanged(
                    "Geospatial anchor failed: " +
                        (
                            exception.message
                                ?: exception.javaClass
                                    .simpleName
                        )
                )
            }
        }
    ) {

        /*
         * All radar points are children of ONE geospatial
         * anchor.
         *
         * This is critical.
         *
         * We do NOT create one ARCore anchor per radar gate.
         */
        geospatialAnchor?.let { anchor ->

            io.github.sceneview.AnchorNode(
                anchor = anchor
            ) {

                renderPoints.forEach { point ->

                    RadarPointNode(
                        point = point,
                        weakMaterial = weakMaterial,
                        lightMaterial = lightMaterial,
                        moderateMaterial = moderateMaterial,
                        strongMaterial = strongMaterial
                    )
                }
            }
        }
    }
}

@Composable
private fun RadarPointNode(
    point: RadarPoint,
    weakMaterial: com.google.filament.MaterialInstance,
    lightMaterial: com.google.filament.MaterialInstance,
    moderateMaterial: com.google.filament.MaterialInstance,
    strongMaterial: com.google.filament.MaterialInstance
) {

    val material =
        when {

            point.reflectivityDbz >= 50f ->
                strongMaterial

            point.reflectivityDbz >= 40f ->
                moderateMaterial

            point.reflectivityDbz >= 30f ->
                lightMaterial

            else ->
                weakMaterial
        }

    /*
     * ARCore Geospatial anchors use:
     *
     * X = East
     * Y = Up
     * Z = South
     *
     * RadarPoint stores North as positive.
     *
     * Therefore:
     *
     * SceneView Z = -North
     */
    SphereNode(
        radius = 0.06f,
        stacks = 6,
        slices = 6,
        position = Position(
            x = point.eastMeters,
            y = point.upMeters,
            z = -point.northMeters
        ),
        materialInstance = material
    )
}