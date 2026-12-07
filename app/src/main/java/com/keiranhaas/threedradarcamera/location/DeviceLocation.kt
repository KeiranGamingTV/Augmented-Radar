package com.keiranhaas.threedradarcamera.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit

object DeviceLocation {

    fun hasPreciseLocationPermission(
        context: Context
    ): Boolean {

        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun getCurrentLocation(
        context: Context
    ): Location? {

        if (
            !hasPreciseLocationPermission(
                context
            )
        ) {
            return null
        }

        val client =
            LocationServices
                .getFusedLocationProviderClient(
                    context
                )

        val cancellationSource =
            CancellationTokenSource()

        return try {

            Tasks.await(
                client.getCurrentLocation(
                    Priority.PRIORITY_HIGH_ACCURACY,
                    cancellationSource.token
                ),
                10,
                TimeUnit.SECONDS
            )

        } catch (_: Exception) {

            null

        } finally {

            cancellationSource.cancel()
        }
    }
}