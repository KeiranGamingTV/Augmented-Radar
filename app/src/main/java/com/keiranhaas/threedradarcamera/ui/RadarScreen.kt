package com.keiranhaas.threedradarcamera.ui

import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.keiranhaas.threedradarcamera.ar.RadarScene
import com.keiranhaas.threedradarcamera.radar.SyntheticRadar

@Composable
fun RadarScreen() {

    var radarPoints by remember {
        mutableStateOf(SyntheticRadar.create())
    }

    var status by remember {
        mutableStateOf(
            "Synthetic radar loaded • ${radarPoints.size} points"
        )
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {

        /*
         * AR camera + synthetic radar volume.
         */
        RadarScene(
            modifier = Modifier.fillMaxSize(),
            radarPoints = radarPoints
        )

        /*
         * Small diagnostic overlay.
         *
         * This is temporary and will eventually become
         * the real radar controls/HUD.
         */
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(
                    top = 24.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
            color = Color.Black.copy(alpha = 0.70f),
            tonalElevation = 4.dp
        ) {

            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                Text(
                    text = "AUGMENTED RADAR",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )

                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White
                )

                Text(
                    text = "TEST MODE • SYNTHETIC RADAR",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.75f)
                )
            }
        }

        /*
         * Temporary test controls.
         */
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp),
            color = Color.Black.copy(alpha = 0.70f),
            tonalElevation = 4.dp
        ) {

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.Center
            ) {

                Button(
                    onClick = {
                        radarPoints = SyntheticRadar.create()

                        status =
                            "Synthetic radar reloaded • " +
                                "${radarPoints.size} points"
                    }
                ) {
                    Text("Reload Test Radar")
                }
            }
        }
    }
}