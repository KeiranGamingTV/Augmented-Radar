package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarPoint
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object SyntheticRadar {

    private val tiltAngles = listOf(
        0.5f,
        1.0f,
        1.5f,
        2.0f,
        3.0f,
        4.5f
    )

    fun create(): List<RadarPoint> {
        val points = ArrayList<RadarPoint>()

        for (elevation in tiltAngles) {
            val elevationRadians =
                Math.toRadians(elevation.toDouble())

            for (azimuth in 0 until 360 step 4) {
                val azimuthRadians =
                    Math.toRadians(azimuth.toDouble())

                for (range in 1_000..40_000 step 1_000) {

                    val horizontalRange =
                        range * cos(elevationRadians)

                    /*
                     * Meteorological azimuth:
                     *
                     * 0°   = North
                     * 90°  = East
                     * 180° = South
                     * 270° = West
                     */
                    val east =
                        (horizontalRange * sin(azimuthRadians)).toFloat()

                    val north =
                        (horizontalRange * cos(azimuthRadians)).toFloat()

                    val up =
                        (range * sin(elevationRadians)).toFloat()

                    /*
                     * Synthetic storm cell.
                     *
                     * The storm is intentionally offset from the radar
                     * so that the 3D structure is obvious when viewed
                     * through AR.
                     */
                    val stormEast = 10_000f
                    val stormNorth = 18_000f

                    val horizontalDistance =
                        sqrt(
                            (east - stormEast) * (east - stormEast) +
                                (north - stormNorth) * (north - stormNorth)
                        )

                    /*
                     * Give the storm a vertical structure.
                     *
                     * Higher tilts become weaker, producing a
                     * recognizable 3D storm column rather than
                     * identical copies of the same 2D sweep.
                     */
                    val tiltFactor = when {
                        elevation <= 1.0f -> 1.00f
                        elevation <= 2.0f -> 0.90f
                        elevation <= 3.0f -> 0.75f
                        else -> 0.55f
                    }

                    val reflectivity = when {
                        horizontalDistance < 2_000f ->
                            58f * tiltFactor

                        horizontalDistance < 4_000f ->
                            50f * tiltFactor

                        horizontalDistance < 6_000f ->
                            42f * tiltFactor

                        horizontalDistance < 8_000f ->
                            34f * tiltFactor

                        horizontalDistance < 10_000f ->
                            26f * tiltFactor

                        else ->
                            0f
                    }

                    /*
                     * Only create gates that would actually be
                     * interesting to the radar display.
                     */
                    if (reflectivity >= 20f) {
                        points += RadarPoint(
                            eastMeters = east,
                            upMeters = up,
                            northMeters = north,
                            reflectivityDbz = reflectivity,
                            azimuthDegrees = azimuth.toFloat(),
                            elevationDegrees = elevation,
                            rangeMeters = range.toFloat()
                        )
                    }
                }
            }
        }

        return points
    }
}