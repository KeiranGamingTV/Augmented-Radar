package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarSweep
import com.keiranhaas.threedradarcamera.model.RadarVolume
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Clearly labelled test volume for checking rendering without network data.
 *
 * Reflectivity comes from one analytic 3D storm field, so every tilt samples
 * the same storm at its true beam height. It is never mixed with real data.
 */
object SyntheticRadar {

    private val elevations = floatArrayOf(
        0.5f, 0.9f, 1.3f, 1.8f, 2.4f, 3.1f, 4.0f, 5.1f, 6.4f, 8.0f, 10.0f, 12.5f, 15.6f, 19.5f
    )

    private const val GATE_SPACING_METERS = 250f
    private const val FIRST_GATE_METERS = 2_125f
    private const val GATE_COUNT = 480
    private const val RADIAL_COUNT = 360

    private const val STORM_EAST_METERS = 15_000.0
    private const val STORM_NORTH_METERS = 25_000.0

    fun create(
        latitude: Double,
        longitude: Double,
        groundAltitudeMeters: Double,
        anchorAltitudeMeters: Double,
        altitudeIsEllipsoidal: Boolean
    ): RadarVolume {
        val frame = RadarGeometry.SiteFrame(latitude, 0.0)
        val scene = FloatArray(3)

        val sweeps = elevations.mapIndexed { index, elevation ->
            val values = ShortArray(RADIAL_COUNT * GATE_COUNT) { RadarSweep.NO_DATA }
            for (radial in 0 until RADIAL_COUNT) {
                val azimuth = radial + 0.5
                for (gate in 0 until GATE_COUNT) {
                    val range = FIRST_GATE_METERS + gate * GATE_SPACING_METERS
                    frame.toScene(range.toDouble(), azimuth, elevation.toDouble(), scene, 0)
                    val dbz = stormReflectivity(
                        east = scene[0].toDouble(),
                        north = -scene[2].toDouble(),
                        heightAboveGround = heightAboveGround(scene)
                    )
                    if (dbz >= 0.0) {
                        values[radial * GATE_COUNT + gate] = (dbz * 10.0).roundToInt().toShort()
                    }
                }
            }

            RadarSweep(
                elevationNumber = index + 1,
                elevationDegrees = elevation,
                firstGateMeters = FIRST_GATE_METERS,
                gateSpacingMeters = GATE_SPACING_METERS,
                gateCount = GATE_COUNT,
                azimuthSpacingDegrees = 1f,
                azimuthDegrees = FloatArray(RADIAL_COUNT) { it + 0.5f },
                radialElevationDegrees = FloatArray(RADIAL_COUNT) { elevation },
                reflectivityTenths = values
            )
        }

        return RadarVolume(
            radarId = "SYNTHETIC",
            radarLatitude = latitude,
            radarLongitude = longitude,
            radarAltitudeMeters = groundAltitudeMeters,
            feedhornHeightMeters = 0.0,
            generatedAtMillis = System.currentTimeMillis(),
            sweeps = sweeps,
            isSynthetic = true,
            anchorAltitudeMeters = anchorAltitudeMeters,
            geoidCorrected = altitudeIsEllipsoidal
        )
    }

    private fun heightAboveGround(scene: FloatArray): Double {
        val horizontal = sqrt(scene[0].toDouble() * scene[0] + scene[2].toDouble() * scene[2])
        val earthRadius = 6_371_000.0
        val up = scene[1].toDouble()
        return sqrt(horizontal * horizontal + (earthRadius + up) * (earthRadius + up)) - earthRadius
    }

    private fun stormReflectivity(east: Double, north: Double, heightAboveGround: Double): Double {
        val dx = east - STORM_EAST_METERS
        val dy = north - STORM_NORTH_METERS
        val distance = sqrt(dx * dx + dy * dy)

        val coreTop = 13_000.0
        if (heightAboveGround > coreTop) return -1.0

        val coreRadius = 6_000.0 * (1.0 - 0.35 * heightAboveGround / coreTop)
        val core = 62.0 * exp(-(distance * distance) / (2.0 * coreRadius * coreRadius)) *
            (1.0 - 0.55 * heightAboveGround / coreTop)

        val anvil =
            if (heightAboveGround in 9_000.0..12_500.0 && dx > -5_000.0 && dx < 45_000.0) {
                22.0 * exp(-(dy * dy) / (2.0 * 9_000.0 * 9_000.0))
            } else {
                0.0
            }

        val stratiform =
            if (heightAboveGround < 4_500.0) {
                24.0 * exp(-(distance * distance) / (2.0 * 28_000.0 * 28_000.0))
            } else {
                0.0
            }

        val value = max(core, max(anvil, stratiform))
        return if (value >= 5.0) value else -1.0
    }
}