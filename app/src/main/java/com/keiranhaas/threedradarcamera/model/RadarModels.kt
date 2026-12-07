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

data class RadarPoint(
    /**
     * Radar-relative East / Up / North coordinates.
     *
     * X = East
     * Y = Up
     * Z = North
     *
     * RadarScene converts North to SceneView's -Z
     * because ARCore Geospatial anchors use EUS:
     *
     * X = East
     * Y = Up
     * Z = South
     */
    val eastMeters: Float,
    val upMeters: Float,
    val northMeters: Float,

    val reflectivityDbz: Float,

    val azimuthDegrees: Float,
    val elevationDegrees: Float,
    val rangeMeters: Float
)

data class RadarTilt(
    val elevationNumber: Int,
    val elevationDegrees: Float,
    val points: List<RadarPoint>
)

data class RadarVolume(
    val radarId: String,
    val radarLatitude: Double,
    val radarLongitude: Double,

    /**
     * Radar site elevation above mean sea level as supplied
     * by the NEXRAD VOL data block.
     *
     * Phase 2 initially uses this as an approximation to the
     * WGS84 ellipsoid altitude required by ARCore.
     *
     * A future geoid/terrain correction will improve this.
     */
    val radarAltitudeMeters: Double,

    val generatedAtMillis: Long,

    val tilts: List<RadarTilt>
) {
    val pointCount: Int
        get() = tilts.sumOf { it.points.size }

    val allPoints: List<RadarPoint>
        get() = tilts.flatMap { it.points }
}