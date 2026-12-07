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
    val xMeters: Float,
    val yMeters: Float,
    val zMeters: Float,
    val reflectivityDbz: Float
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
}