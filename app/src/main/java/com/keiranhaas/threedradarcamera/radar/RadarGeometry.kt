package com.keiranhaas.threedradarcamera.radar

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object RadarGeometry {

    private const val EARTH_RADIUS_METERS = 6_371_008.8

    /*
     * Standard weather-radar 4/3 Earth model.
     *
     * This is an approximation of standard atmospheric
     * refraction and Earth curvature.
     */
    private const val EFFECTIVE_EARTH_RADIUS_FACTOR = 4.0 / 3.0

    data class LocalPoint(
        val eastMeters: Float,
        val upMeters: Float,
        val northMeters: Float
    )

    fun polarToLocal(
        rangeMeters: Double,
        azimuthDegrees: Double,
        elevationDegrees: Double,
        radarAntennaHeightMeters: Double
    ): LocalPoint {

        val elevationRadians =
            Math.toRadians(elevationDegrees)

        val azimuthRadians =
            Math.toRadians(azimuthDegrees)

        val effectiveEarthRadius =
            EARTH_RADIUS_METERS *
                EFFECTIVE_EARTH_RADIUS_FACTOR

        /*
         * Beam-center height above the radar site.
         *
         * This is the standard 4/3-Earth approximation used
         * for weather-radar beam-height calculations.
         */
        val beamHeightAboveRadar =
            sqrt(
                rangeMeters * rangeMeters +
                    effectiveEarthRadius * effectiveEarthRadius +
                    2.0 *
                    rangeMeters *
                    effectiveEarthRadius *
                    sin(elevationRadians)
            ) -
                effectiveEarthRadius

        /*
         * Convert the beam geometry to the corresponding
         * ground arc distance.
         */
        val denominator =
            effectiveEarthRadius +
                beamHeightAboveRadar

        val sineCentralAngle =
            (
                rangeMeters *
                    cos(elevationRadians) /
                    denominator
                ).coerceIn(-1.0, 1.0)

        val centralAngle =
            asin(sineCentralAngle)

        val groundDistance =
            EARTH_RADIUS_METERS *
                centralAngle

        /*
         * Meteorological azimuth:
         *
         * 0°   = North
         * 90°  = East
         * 180° = South
         * 270° = West
         */
        val east =
            groundDistance *
                sin(azimuthRadians)

        val north =
            groundDistance *
                cos(azimuthRadians)

        /*
         * Add the physical radar antenna height.
         */
        val up =
            beamHeightAboveRadar +
                radarAntennaHeightMeters

        return LocalPoint(
            eastMeters = east.toFloat(),
            upMeters = up.toFloat(),
            northMeters = north.toFloat()
        )
    }
}