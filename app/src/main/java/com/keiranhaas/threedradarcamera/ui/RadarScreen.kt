package com.keiranhaas.threedradarcamera.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.keiranhaas.threedradarcamera.ar.RadarScene
import com.keiranhaas.threedradarcamera.location.DeviceLocation
import com.keiranhaas.threedradarcamera.model.RadarVolume
import com.keiranhaas.threedradarcamera.network.RadarRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RadarScreen() {

    val context =
        LocalContext.current

    val repository =
        remember {
            RadarRepository()
        }

    val scope =
        rememberCoroutineScope()

    var radarVolume by remember {
        mutableStateOf<RadarVolume?>(null)
    }

    var loading by remember {
        mutableStateOf(false)
    }

    var status by remember {
        mutableStateOf(
            "Locating nearest radar…"
        )
    }

    var geospatialStatus by remember {
        mutableStateOf(
            "Waiting for ARCore…"
        )
    }

    fun loadRadar() {

        if (loading) {
            return
        }

        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) !=
            PackageManager.PERMISSION_GRANTED
        ) {

            status =
                "Precise location permission is required"

            return
        }

        loading = true

        status =
            "Finding nearest NEXRAD radar…"

        scope.launch {

            try {

                val location =
                    withContext(Dispatchers.IO) {
                        DeviceLocation
                            .getCurrentLocation(
                                context
                            )
                    }

                if (location == null) {

                    status =
                        "Unable to determine device location"

                    return@launch
                }

                status =
                    "Downloading latest radar volume…"

                val volume =
                    repository
                        .loadNearestRadarVolume(
                            location
                        )

                radarVolume =
                    volume

                status =
                    "${volume.radarId} loaded • " +
                        "${volume.pointCount} points • " +
                        "${volume.tilts.size} tilts"

            } catch (exception: Exception) {

                status =
                    "Radar error: " +
                        (
                            exception.message
                                ?: exception.javaClass
                                    .simpleName
                        )

            } finally {

                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadRadar()
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {

        RadarScene(
            modifier = Modifier.fillMaxSize(),
            radarVolume = radarVolume,
            onGeospatialStatusChanged = {
                geospatialStatus = it
            }
        )

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(
                    top = 24.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
            color =
                Color.Black.copy(
                    alpha = 0.72f
                ),
            tonalElevation = 4.dp
        ) {

            Column(
                modifier =
                    Modifier.padding(12.dp),
                verticalArrangement =
                    Arrangement.spacedBy(6.dp)
            ) {

                Text(
                    text = "AUGMENTED RADAR",
                    style =
                        MaterialTheme.typography
                            .titleMedium,
                    color = Color.White
                )

                Text(
                    text = status,
                    style =
                        MaterialTheme.typography
                            .bodySmall,
                    color = Color.White
                )

                Text(
                    text = geospatialStatus,
                    style =
                        MaterialTheme.typography
                            .bodySmall,
                    color =
                        Color.White.copy(
                            alpha = 0.80f
                        )
                )

                radarVolume?.let { volume ->

                    Text(
                        text =
                            "${volume.radarId} • " +
                                "%.4f, %.4f".format(
                                    volume.radarLatitude,
                                    volume.radarLongitude
                                ),
                        style =
                            MaterialTheme.typography
                                .labelSmall,
                        color =
                            Color.White.copy(
                                alpha = 0.70f
                            )
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp),
            color =
                Color.Black.copy(
                    alpha = 0.72f
                )
        ) {

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                horizontalArrangement =
                    Arrangement.Center
            ) {

                Button(
                    enabled = !loading,
                    onClick = {
                        loadRadar()
                    }
                ) {

                    Text(
                        if (loading) {
                            "Loading…"
                        } else {
                            "Reload Radar"
                        }
                    )
                }
            }
        }
    }
}