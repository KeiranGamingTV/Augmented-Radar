package com.keiranhaas.threedradarcamera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.keiranhaas.threedradarcamera.ar.RadarScene
import com.keiranhaas.threedradarcamera.location.DeviceLocation
import com.keiranhaas.threedradarcamera.model.RadarPoint
import com.keiranhaas.threedradarcamera.network.RadarRepository
import com.keiranhaas.threedradarcamera.radar.NexradLevel2Parser
import kotlinx.coroutines.launch

@Composable
fun RadarScreen(
    locationProvider: DeviceLocation,
    repository: RadarRepository,
    parser: NexradLevel2Parser
) {

    val scope =
        rememberCoroutineScope()

    var points by remember {
        mutableStateOf<List<RadarPoint>>(
            emptyList()
        )
    }

    var status by remember {
        mutableStateOf(
            "Initializing..."
        )
    }

    var loading by remember {
        mutableStateOf(false)
    }

    var minimumDbz by remember {
        mutableFloatStateOf(10f)
    }

    Box(
        modifier =
            Modifier.fillMaxSize()
    ) {

        RadarScene(
            modifier =
                Modifier.fillMaxSize(),
            radarPoints =
                points.filter {
                    it.reflectivityDbz >= minimumDbz
                }
        )

        Card(
            modifier =
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(16.dp)
                    .fillMaxWidth(),
            shape =
                RoundedCornerShape(20.dp)
        ) {

            Column(
                modifier =
                    Modifier.padding(16.dp),
                verticalArrangement =
                    Arrangement.spacedBy(8.dp)
            ) {

                Text(
                    text = "AUGMENTED RADAR",
                    style =
                        MaterialTheme.typography.titleLarge
                )

                Text(
                    text = status,
                    style =
                        MaterialTheme.typography.bodyMedium
                )

                Text(
                    text =
                        "Minimum reflectivity: " +
                                "${minimumDbz.toInt()} dBZ"
                )

                Slider(
                    value = minimumDbz,
                    onValueChange = {
                        minimumDbz = it
                    },
                    valueRange =
                        0f..60f
                )

                Row(
                    modifier =
                        Modifier.fillMaxWidth(),
                    horizontalArrangement =
                        Arrangement.End
                ) {

                    Button(
                        enabled = !loading,
                        onClick = {

                            scope.launch {

                                loading = true

                                try {

                                    status =
                                        "Finding nearest radar..."

                                    val position =
                                        locationProvider
                                            .getCurrentLocation()

                                    if (position == null) {

                                        status =
                                            "Unable to determine location."

                                        return@launch
                                    }

                                    val site =
                                        repository
                                            .findNearestRadar(
                                                position.latitude,
                                                position.longitude
                                            )

                                    if (site == null) {

                                        status =
                                            "No radar site found."

                                        return@launch
                                    }

                                    status =
                                        "Downloading ${site.id}..."

                                    val raw =
                                        repository
                                            .downloadLatestVolume(
                                                site.id
                                            )

                                    status =
                                        "Decoding Level II..."

                                    val volume =
                                        parser.parse(
                                            raw,
                                            site.elevationMeters
                                        )

                                    points =
                                        volume.tilts
                                            .flatMap {
                                                it.points
                                            }

                                    status =
                                        "${site.id} • " +
                                                "${points.size} points"

                                } catch (error: Throwable) {

                                    status =
                                        error.message
                                            ?: "Radar error"

                                } finally {

                                    loading = false
                                }
                            }
                        }
                    ) {

                        if (loading) {

                            CircularProgressIndicator(
                                modifier =
                                    Modifier.height(20.dp)
                            )

                        } else {

                            Text("Refresh radar")
                        }
                    }
                }
            }
        }
    }
}