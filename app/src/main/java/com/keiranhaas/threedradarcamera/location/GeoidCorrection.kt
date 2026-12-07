package com.keiranhaas.threedradarcamera.location

import android.content.Context
import android.location.Location
import android.location.altitude.AltitudeConverter
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import com.keiranhaas.threedradarcamera.model.RadarVolume

object GeoidCorrection {

    data class Result(
        val ellipsoidAltitudeMeters: Double,
        val corrected: Boolean
    )

    @WorkerThread
    fun geoidUndulationMeters(
        context: Context,
        latitude: Double,
        longitude: Double
    ): Double? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        return runCatching {
            undulationApi34(context, latitude, longitude)
        }.getOrNull()
    }

    @WorkerThread
    fun mslToEllipsoid(
        context: Context,
        latitude: Double,
        longitude: Double,
        mslAltitudeMeters: Double
    ): Result {
        val undulation = geoidUndulationMeters(context, latitude, longitude)
            ?: return Result(mslAltitudeMeters, false)
        return Result(mslAltitudeMeters + undulation, true)
    }

    @WorkerThread
    fun correctVolume(
        context: Context,
        volume: RadarVolume
    ): RadarVolume {
        if (volume.isSynthetic || volume.geoidCorrected) return volume
        val result = mslToEllipsoid(
            context,
            volume.radarLatitude,
            volume.radarLongitude,
            volume.radarAltitudeMeters
        )
        return volume.copy(
            anchorAltitudeMeters = result.ellipsoidAltitudeMeters,
            geoidCorrected = result.corrected
        )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun undulationApi34(
        context: Context,
        latitude: Double,
        longitude: Double
    ): Double? {
        val probe = Location("geoid").apply {
            this.latitude = latitude
            this.longitude = longitude
            altitude = 0.0
        }
        AltitudeConverter().addMslAltitudeToLocation(context, probe)
        if (!probe.hasMslAltitude()) return null
        return -probe.mslAltitudeMeters
    }
}