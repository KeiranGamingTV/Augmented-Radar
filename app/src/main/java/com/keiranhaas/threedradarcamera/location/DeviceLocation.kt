package com.keiranhaas.threedradarcamera.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class DevicePosition(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double
)

class DeviceLocation(
    context: Context
) {

    private val client =
        LocationServices.getFusedLocationProviderClient(context)

    fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            client.applicationContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    client.applicationContext,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun getCurrentLocation(): DevicePosition? {

        if (!hasPermission()) {
            return null
        }

        return suspendCancellableCoroutine { continuation ->

            client.getCurrentLocation(
                Priority.PRIORITY_HIGH_ACCURACY,
                null
            ).addOnSuccessListener { location ->

                if (location == null) {
                    continuation.resume(null)
                } else {
                    continuation.resume(
                        DevicePosition(
                            latitude = location.latitude,
                            longitude = location.longitude,
                            altitudeMeters = location.altitude
                        )
                    )
                }

            }.addOnFailureListener {
                continuation.resume(null)
            }
        }
    }
}