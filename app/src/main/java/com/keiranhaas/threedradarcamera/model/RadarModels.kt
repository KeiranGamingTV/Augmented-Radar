package com.keiranhaas.threedradarcamera.model

data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double
)

data class RadarSite(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double
)

data class RadarGate(
    val rangeMeters: Float,
    val azimuthDegrees: Float,
    val elevationDegrees: Float,
    val reflectivityDbz: Float
)

/**
 * One elevation scan stored as a regular radial x gate grid.
 *
 * Radials are sorted by azimuth. Reflectivity is stored as tenths of dBZ;
 * [NO_DATA] marks gates that were missing or range folded in the source file.
 */
class RadarSweep(
    val elevationNumber: Int,
    val elevationDegrees: Float,
    val firstGateMeters: Float,
    val gateSpacingMeters: Float,
    val gateCount: Int,
    val azimuthSpacingDegrees: Float,
    val azimuthDegrees: FloatArray,
    val radialElevationDegrees: FloatArray,
    val reflectivityTenths: ShortArray
) {
    val radialCount: Int
        get() = azimuthDegrees.size

    val validGateCount: Int by lazy {
        reflectivityTenths.count { it != NO_DATA }
    }

    val maximumRangeMeters: Float
        get() = firstGateMeters + (gateCount - 0.5f) * gateSpacingMeters

    fun dbzAt(radial: Int, gate: Int): Float {
        val value = reflectivityTenths[radial * gateCount + gate]
        return if (value == NO_DATA) Float.NaN else value / 10f
    }

    fun gateCenterRangeMeters(gate: Int): Float =
        firstGateMeters + gate * gateSpacingMeters

    companion object {
        const val NO_DATA: Short = Short.MIN_VALUE
    }
}

data class RadarVolume(
    val radarId: String,
    val radarLatitude: Double,
    val radarLongitude: Double,

    /** Radar site ground elevation above mean sea level (VOL block). */
    val radarAltitudeMeters: Double,

    /** Antenna feedhorn height above the site ground (VOL block). */
    val feedhornHeightMeters: Double,

    val generatedAtMillis: Long,

    val sweeps: List<RadarSweep>,

    val isSynthetic: Boolean = false,

    /**
     * Altitude passed to ARCore. ARCore expects WGS84 ellipsoid height;
     * this equals [radarAltitudeMeters] until a geoid correction is applied.
     */
    val anchorAltitudeMeters: Double = radarAltitudeMeters,

    val geoidCorrected: Boolean = false,

    val parserWarnings: List<String> = emptyList()
) {
    val pointCount: Int
        get() = sweeps.sumOf { it.validGateCount }
}