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
import com.keiranhaas.threedradarcamera.radar.SyntheticRadar

@Composable
fun RadarScreen() {

    val scope =
        rememberCoroutineScope()

    var points by remember {
        mutableStateOf(
            SyntheticRadar.create()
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

        points =
            SyntheticRadar.create()

        status =
            "Synthetic radar loaded • " +
                    "${points.size} points"
    }
) {
    Text("Reload test radar")
}
                }
            }
        }
    }
}