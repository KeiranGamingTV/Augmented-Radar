package com.keiranhaas.threedradarcamera.ar

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.sceneview.ar.ARSceneView
import io.github.sceneview.math.Color
import io.github.sceneview.math.Position
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMaterialLoader
import com.keiranhaas.threedradarcamera.model.RadarPoint

@Composable
fun RadarScene(
    modifier: Modifier = Modifier,
    radarPoints: List<RadarPoint>
) {

    val engine = rememberEngine()

    val materialLoader =
        rememberMaterialLoader(engine)

    val weakMaterial =
        remember(materialLoader) {
            materialLoader.createColorInstance(
                Color(
                    0.20f,
                    0.65f,
                    1.00f,
                    0.55f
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
                    0.60f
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
                    0.65f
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
                    0.75f
                ),
                unlit = true
            )
        }

    ARSceneView(
        modifier = modifier.fillMaxSize(),

        planeRenderer = false,

        sessionConfiguration = { session, config ->

            config.depthMode =
                if (
                    session.isDepthModeSupported(
                        com.google.ar.core.Config.DepthMode.AUTOMATIC
                    )
                ) {
                    com.google.ar.core.Config.DepthMode.AUTOMATIC
                } else {
                    com.google.ar.core.Config.DepthMode.DISABLED
                }

            config.instantPlacementMode =
                com.google.ar.core.Config.InstantPlacementMode.DISABLED

            config.lightEstimationMode =
                com.google.ar.core.Config.LightEstimationMode.ENVIRONMENTAL_HDR
        }
    ) {

        /*
         * TEMPORARY RENDERER
         *
         * We intentionally limit the number of points during
         * development. A complete NEXRAD volume can contain
         * hundreds of thousands of gates.
         */
        radarPoints
            .take(2500)
            .forEachIndexed { index, point ->

                val material =
                    when {
                        point.reflectivityDbz >= 50f ->
                            strongMaterial

                        point.reflectivityDbz >= 40f ->
                            moderateMaterial

                        point.reflectivityDbz >= 20f ->
                            lightMaterial

                        else ->
                            weakMaterial
                    }

                /*
                 * SceneView/ARCore:
                 *
                 * X = east
                 * Y = up
                 * Z = toward camera
                 *
                 * Our radar model uses:
                 *
                 * X = east
                 * Y = up
                 * Z = north
                 *
                 * The sign is therefore inverted when entering
                 * the SceneView coordinate system.
                 */

                io.github.sceneview.SphereNode(
                    radius = 0.035f,
                    position = Position(
                        x = point.eastMeters,
                        y = point.upMeters,
                        z = -point.northMeters
                    ),
                    materialInstance = material
                )
            }
    }
}