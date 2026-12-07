package com.keiranhaas.threedradarcamera.radar

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Converts radar beam coordinates into the anchor's local tangent frame.
 *
 * Beam propagation uses the standard 4/3 effective-Earth model
 * (Doviak & Zrnic eq. 2.28): height above the antenna and great-circle
 * ground distance. Those are then placed in a flat local frame tangent to
 * the WGS84 ellipsoid at the radar site, using the ellipsoid's
 * normal-section radius of curvature along each azimuth. This keeps the
 * Earth's curvature (about 4 km of drop at 230 km) instead of treating
 * beam height as a flat-plane Y value.
 *
 * Output axes match ARCore Geospatial EUS anchors: X = East, Y = Up, Z = South.
 */
object RadarGeometry {

    private const val WGS84_SEMI_MAJOR_AXIS = 6_378_137.0
    private const val WGS84_ECCENTRICITY_SQUARED = 6.69437999014e-3
    private const val EFFECTIVE_EARTH_RADIUS_FACTOR = 4.0 / 3.0

    /** WSR-88D nominal 3 dB beamwidth. */
    const val NEXRAD_BEAMWIDTH_DEGREES = 0.95f

    data class LocalPoint(
        val eastMeters: Float,
        val upMeters: Float,
        val northMeters: Float
    )

    class SiteFrame(
        latitudeDegrees: Double,
        val antennaHeightMeters: Double
    ) {
        private val meridionalRadius: Double
        private val primeVerticalRadius: Double

        init {
            val sinLatitude = sin(Math.toRadians(latitudeDegrees))
            val w = 1.0 - WGS84_ECCENTRICITY_SQUARED * sinLatitude * sinLatitude
            primeVerticalRadius = WGS84_SEMI_MAJOR_AXIS / sqrt(w)
            meridionalRadius =
                WGS84_SEMI_MAJOR_AXIS * (1.0 - WGS84_ECCENTRICITY_SQUARED) / (w * sqrt(w))
        }

        fun earthRadius(sinAzimuth: Double, cosAzimuth: Double): Double =
            1.0 / (
                cosAzimuth * cosAzimuth / meridionalRadius +
                    sinAzimuth * sinAzimuth / primeVerticalRadius
                )

        /**
         * Writes scene coordinates (east, up, south) of the beam centre at
         * [rangeMeters] slant range into [out] starting at [offset].
         */
        fun toScene(
            rangeMeters: Double,
            azimuthDegrees: Double,
            elevationDegrees: Double,
            out: FloatArray,
            offset: Int
        ) {
            val azimuth = Math.toRadians(azimuthDegrees)
            val sinAzimuth = sin(azimuth)
            val cosAzimuth = cos(azimuth)
            val earthRadius = earthRadius(sinAzimuth, cosAzimuth)
            val effectiveRadius = earthRadius * EFFECTIVE_EARTH_RADIUS_FACTOR

            val elevation = Math.toRadians(elevationDegrees)
            val heightAboveAntenna =
                sqrt(
                    rangeMeters * rangeMeters +
                        effectiveRadius * effectiveRadius +
                        2.0 * rangeMeters * effectiveRadius * sin(elevation)
                ) - effectiveRadius

            val centralAngle =
                EFFECTIVE_EARTH_RADIUS_FACTOR *
                    asin(
                        (rangeMeters * cos(elevation) / (effectiveRadius + heightAboveAntenna))
                            .coerceIn(-1.0, 1.0)
                    )

            val radius = earthRadius + antennaHeightMeters + heightAboveAntenna
            val horizontal = radius * sin(centralAngle)
            val up = radius * cos(centralAngle) - earthRadius

            out[offset] = (horizontal * sinAzimuth).toFloat()
            out[offset + 1] = up.toFloat()
            out[offset + 2] = (-horizontal * cosAzimuth).toFloat()
        }
    }

    fun polarToLocal(
        rangeMeters: Double,
        azimuthDegrees: Double,
        elevationDegrees: Double,
        radarAntennaHeightMeters: Double,
        radarLatitudeDegrees: Double
    ): LocalPoint {
        val scene = FloatArray(3)
        SiteFrame(radarLatitudeDegrees, radarAntennaHeightMeters)
            .toScene(rangeMeters, azimuthDegrees, elevationDegrees, scene, 0)
        return LocalPoint(
            eastMeters = scene[0],
            upMeters = scene[1],
            northMeters = -scene[2]
        )
    }
}