package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarPoint
import com.keiranhaas.threedradarcamera.model.RadarVolume

data class RadarDisplaySettings(
    val minimumDbz: Float = 5f,
    val maximumRangeMeters: Float = 230_000f,
    val maximumPoints: Int = 4_000
)

object RadarPointFilter {

    fun filter(
        volume: RadarVolume,
        settings: RadarDisplaySettings
    ): List<RadarPoint> {

        val validTilts =
            volume.tilts
                .sortedBy { it.elevationNumber }

        val filteredTilts =
            validTilts.map { tilt ->

                tilt.points.filter { point ->
                    point.reflectivityDbz.isFinite() &&
                        point.reflectivityDbz >= settings.minimumDbz &&
                        point.rangeMeters.isFinite() &&
                        point.rangeMeters in 0f..settings.maximumRangeMeters &&
                        point.eastMeters.isFinite() &&
                        point.upMeters.isFinite() &&
                        point.northMeters.isFinite()
                }
            }

        val allPoints =
            filteredTilts.flatten()

        if (
            allPoints.size <= settings.maximumPoints ||
            settings.maximumPoints <= 0
        ) {
            return if (settings.maximumPoints <= 0) {
                emptyList()
            } else {
                allPoints
            }
        }

        /*
         * Allocate a proportional number of render points
         * to each tilt so that a large low-elevation sweep
         * cannot completely eliminate higher elevation data.
         */
        val totalPoints =
            allPoints.size

        val result =
            ArrayList<RadarPoint>(
                settings.maximumPoints
            )

        filteredTilts.forEach { tiltPoints ->

            if (tiltPoints.isEmpty()) {
                return@forEach
            }

            val allocation =
                (
                    settings.maximumPoints.toDouble() *
                        tiltPoints.size /
                        totalPoints
                    ).toInt().coerceAtLeast(1)

            val count =
                minOf(
                    allocation,
                    tiltPoints.size
                )

            if (count >= tiltPoints.size) {
                result.addAll(tiltPoints)
            } else {

                val stride =
                    tiltPoints.size.toDouble() / count

                repeat(count) { index ->

                    val sourceIndex =
                        (index * stride).toInt()
                            .coerceIn(
                                0,
                                tiltPoints.lastIndex
                            )

                    result += tiltPoints[sourceIndex]
                }
            }
        }

        /*
         * Enforce the hard rendering limit if rounding
         * caused the proportional allocations to exceed it.
         */
        return result.take(settings.maximumPoints)
    }
}