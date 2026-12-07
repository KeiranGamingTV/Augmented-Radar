package com.keiranhaas.threedradarcamera.ar

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.keiranhaas.threedradarcamera.model.RadarPoint
import io.github.sceneview.SphereNode
import io.github.sceneview.ar.ARSceneView
import io.github.sceneview.math.Color
import io.github.sceneview.math.Position
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMaterialLoader

@Composable
fun RadarScene(
    modifier: Modifier = Modifier,
    radarPoints: List<RadarPoint>
) {
    val engine = rememberEngine()
    val materialLoader = rememberMaterialLoader(engine)

    /*
     * Radar color scale.
     *
     * These are intentionally unlit because radar
     * reflectivity is data visualization, not a
     * physically lit 3D object.
     */
    val weakMaterial = remember(materialLoader) {
        materialLoader.createColorInstance(
            Color(
                red = 0.20f,
                green = 0.65f,
                blue = 1.00f,
                alpha = 0.70f
            ),
            unlit = true
        )
    }

    val lightMaterial = remember(materialLoader) {
        materialLoader.createColorInstance(
            Color(
                red = 0.20f,
                green = 1.00f,
                blue = 0.30f,
                alpha = 0.75f
            ),
            unlit = true
        )
    }

    val moderateMaterial = remember(materialLoader) {
        materialLoader.createColorInstance(
            Color(
                red = 1.00f,
                green = 0.90f,
                blue = 0.10f,
                alpha = 0.80f
            ),
            unlit = true
        )
    }

    val strongMaterial = remember(materialLoader) {
        materialLoader.createColorInstance(
            Color(
                red = 1.00f,
                green = 0.20f,
                blue = 0.05f,
                alpha = 0.90f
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
         * Keep this limit during Phase 1.
         *
         * We deliberately do NOT create thousands of
         * high-resolution spheres because this is only
         * our validation renderer.
         *
         * The production radar renderer will eventually
         * use MeshNode/voxel geometry instead.
         */
        radarPoints
            .take(2_500)
            .forEach { point ->

                val material = when {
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
                 * SceneView uses:
                 *
                 * X = right
                 * Y = up
                 * Z = toward the viewer
                 *
                 * Our radar coordinates are:
                 *
                 * X = East
                 * Y = Up
                 * Z = North
                 *
                 * Therefore North is negated here so that
                 * positive north extends away from the camera
                 * in the initial AR view.
                 *
                 * This is only a temporary local visualization.
                 * Phase 2 will replace this with the proper
                 * Geospatial coordinate transformation.
                 */
                SphereNode(
                    radius = 0.06f,
                    stacks = 8,
                    slices = 8,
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