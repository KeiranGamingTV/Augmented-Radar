package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarPoint
import kotlin.math.cos
import kotlin.math.sin

object SyntheticRadar {

    fun create(): List<RadarPoint> {

        val points =
            ArrayList<RadarPoint>()

        /*
         * Create several concentric radar rings.
         *
         * This gives us an obvious 3D shape when viewed
         * through the camera.
         */

        val tilts =
            listOf(
                0.5f,
                1.0f,
                1.5f,
                2.0f,
                3.0f,
                4.5f
            )

        for (elevation in tilts) {

            val elevationRadians =
                Math.toRadians(
                    elevation.toDouble()
                )

            for (
                azimuth in
                0 until 360 step 6
            ) {

                val azimuthRadians =
                    Math.toRadians(
                        azimuth.toDouble()
                    )

                for (
                    range in
                    1000..30000 step 2000
                ) {

                    val horizontal =
                        range *
                                cos(elevationRadians)

                    val east =
                        (
                            horizontal *
                                    sin(azimuthRadians)
                            ).toFloat()

                    val north =
                        (
                            horizontal *
                                    cos(azimuthRadians)
                            ).toFloat()

                    val up =
                        (
                            range *
                                    sin(elevationRadians)
                            ).toFloat()

                    /*
                     * Create a synthetic storm structure
                     * toward the northeast.
                     */

                    val stormEast =
                        10_000f

                    val stormNorth =
                        18_000f

                    val distanceToStorm =
                        kotlin.math.sqrt(
                            (
                                east -
                                        stormEast
                                ).pow(2) +
                                        (
                                            north -
                                                    stormNorth
                                            ).pow(2)
                        )

                    val reflectivity =
                        when {
                            distanceToStorm < 2500f ->
                                55f

                            distanceToStorm < 5000f ->
                                45f

                            distanceToStorm < 7500f ->
                                35f

                            distanceToStorm < 10000f ->
                                25f

                            else ->
                                5f
                        }

                    if (reflectivity >= 20f) {

                        points +=
                            RadarPoint(
                                eastMeters = east,
                                upMeters = up,
                                northMeters = north,
                                reflectivityDbz =
                                    reflectivity,
                                azimuthDegrees =
                                    azimuth.toFloat(),
                                elevationDegrees =
                                    elevation,
                                rangeMeters =
                                    range.toFloat()
                            )
                    }
                }
            }
        }

        return points
    }

    private fun Float.pow(
        exponent: Int
    ): Float {
        return toDouble()
            .let { value ->
                Math.pow(
                    value,
                    exponent.toDouble()
                ).toFloat()
            }
    }
}