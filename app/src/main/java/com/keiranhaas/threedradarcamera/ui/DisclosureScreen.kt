package com.keiranhaas.threedradarcamera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp

private const val ARCORE_PRIVACY_URL =
    "https://support.google.com/ar?p=how-google-play-services-for-ar-handles-your-data"

@Composable
fun DisclosureScreen(
    onUseAr: () -> Unit,
    onUseCompass: () -> Unit
) {
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B1B2B))
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Augmented Radar",
            style = MaterialTheme.typography.headlineMedium,
            color = Color.White
        )

        Text(
            text = "AR camera mode",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        Text(
            text = "Shows radar in 3D over your camera view. It uses Google's ARCore " +
                    "Geospatial API to work out where you are and which way you are facing. " +
                    "This application runs on Google Play Services for AR (ARCore), which is " +
                    "provided by Google and governed by the Google Privacy Policy.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.85f)
        )
        Text(
            text = "To power this session, Google will process sensor data (e.g., camera and location).",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White
        )
        TextButton(
            onClick = { runCatching { uriHandler.openUri(ARCORE_PRIVACY_URL) } }
        ) {
            Text("Learn more")
        }

        Text(
            text = "Compass-only mode",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White
        )
        Text(
            text = "Never opens the camera or ARCore. It uses your location and the phone's " +
                    "compass to show storm distance, direction, motion and warnings on a flat screen.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.85f)
        )

        Text(
            text = "Radar data comes from NOAA's NEXRAD archive on Amazon S3 and warnings come " +
                    "from the National Weather Service. These requests do not include your " +
                    "coordinates, but the radar site you request reveals roughly where you are.",
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.70f)
        )

        Button(
            onClick = onUseAr,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("I understand, use AR camera")
        }
        OutlinedButton(
            onClick = onUseCompass,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Use compass-only mode")
        }
    }
}