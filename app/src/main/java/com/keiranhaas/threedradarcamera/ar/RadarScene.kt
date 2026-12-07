package com.keiranhaas.threedradarcamera.ar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.sceneview.ar.ARSceneView
import io.github.sceneview.math.Color
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMaterialLoader
import com.keiranhaas.threedradarcamera.model.RadarPoint

@Composable
fun RadarScene(
    modifier: Modifier = Modifier,
    radarPoints: List<RadarPoint>
) {

    val engine =
        rememberEngine()

    val materialLoader =
        rememberMaterialLoader(engine)

    val materials =
        remember(materialLoader) {

            listOf(
                Color(
                    0.55f,
                    0.78f,
                    1.0f,
                    0.45f
                ),
                Color(
                    0.18f,
                    0.55f,
                    1.0f,
                    0.50f
                ),
                Color(
                    0.20f,
                    0.80f,
                    0.30f,
                    0.55f
                ),
                Color(
                    1.0f,
                    0.90f,
                    0.15f,
                    0.60f
                ),
                Color(
                    1.0f,
                    0.45f,
                    0.10f,
                    0.65f
                ),
                Color(
                    1.0f,
                    0.10f,
                    0.10f,
                    0.70f
                ),
                Color(
                    1.0f,
                    0.10f,
                    1.0f,
                    0.75f
                )
            ).map {
                materialLoader.createColorInstance(it)
            }
        }

    ARSceneView(
        modifier = modifier,
        engine = engine,

        planeRenderer = false,

        sessionConfiguration = { _, config ->

            config.depthMode =
                com.google.ar.core.Config.DepthMode.AUTOMATIC

            config.instantPlacementMode =
                com.google.ar.core.Config.InstantPlacementMode.DISABLED
        },

        onSessionFailure = {
            // The UI layer will report AR failure.
        }
    ) {

        /*
         * Radar geometry is injected here.
         *
         * The actual mesh lifecycle will be expanded in the
         * next pass so the volume can update without rebuilding
         * the AR session.
         */
    }
}