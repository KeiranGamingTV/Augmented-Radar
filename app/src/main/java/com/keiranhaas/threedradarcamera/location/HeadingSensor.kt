package com.keiranhaas.threedradarcamera.location

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.keiranhaas.threedradarcamera.ar.UserPose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SensorPoseEffect(
    enabled: Boolean,
    onPose: (UserPose) -> Unit
) {
    val context = LocalContext.current
    val currentOnPose by rememberUpdatedState(onPose)
    var location by remember { mutableStateOf<Location?>(null) }

    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        while (true) {
            val fix = withContext(Dispatchers.IO) { DeviceLocation.getCurrentLocation(context) }
            if (fix != null) location = fix
            delay(if (fix == null) 3_000L else 15_000L)
        }
    }

    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose { }

        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: return@DisposableEffect onDispose { }

        val rotation = FloatArray(9)
        val remapped = FloatArray(9)
        val orientation = FloatArray(3)
        var sinHeading = 0.0
        var cosHeading = 0.0
        var started = false
        var lastPostMillis = 0L

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val fix = location ?: return

                SensorManager.getRotationMatrixFromVector(rotation, event.values)
                SensorManager.remapCoordinateSystem(
                    rotation,
                    SensorManager.AXIS_X,
                    SensorManager.AXIS_Z,
                    remapped
                )
                SensorManager.getOrientation(remapped, orientation)

                val declination = GeomagneticField(
                    fix.latitude.toFloat(),
                    fix.longitude.toFloat(),
                    fix.altitude.toFloat(),
                    System.currentTimeMillis()
                ).declination

                val raw = orientation[0].toDouble() + Math.toRadians(declination.toDouble())
                if (!started) {
                    sinHeading = sin(raw)
                    cosHeading = cos(raw)
                    started = true
                } else {
                    sinHeading += (sin(raw) - sinHeading) * 0.25
                    cosHeading += (cos(raw) - cosHeading) * 0.25
                }

                val now = SystemClock.elapsedRealtime()
                if (now - lastPostMillis < 100L) return
                lastPostMillis = now

                val heading =
                    ((Math.toDegrees(atan2(sinHeading, cosHeading)) + 360.0) % 360.0).toFloat()

                currentOnPose(
                    UserPose(
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        headingDegrees = heading,
                        headingAccuracyDegrees = accuracyDegrees(event.accuracy),
                        horizontalAccuracyMeters = fix.accuracy
                    )
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }
}

private fun accuracyDegrees(sensorAccuracy: Int): Float = when (sensorAccuracy) {
    SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> 8f
    SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> 15f
    SensorManager.SENSOR_STATUS_ACCURACY_LOW -> 30f
    else -> 45f
}