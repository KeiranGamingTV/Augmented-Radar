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
     * Radar-local ENU coordinates.
     *
     * X = East
     * Y = Up
     * Z = North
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
    val radarAltitudeMeters: Double,

    val generatedAtMillis: Long,

    val tilts: List<RadarTilt>
) {

    val pointCount: Int
        get() = tilts.sumOf { it.points.size }

    val allPoints: List<RadarPoint>
        get() = tilts.flatMap { it.points }
}