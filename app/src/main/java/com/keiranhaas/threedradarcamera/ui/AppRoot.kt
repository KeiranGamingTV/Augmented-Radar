package com.keiranhaas.threedradarcamera.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.keiranhaas.threedradarcamera.settings.AppPrefs

private enum class Stage { DISCLOSURE, MAIN }

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val prefs = remember { AppPrefs(context) }

    var stage by remember {
        mutableStateOf(if (prefs.modeChosen) Stage.MAIN else Stage.DISCLOSURE)
    }
    var arEnabled by remember { mutableStateOf(prefs.arEnabled) }

    fun chooseCompass() {
        prefs.arEnabled = false
        prefs.modeChosen = true
        arEnabled = false
        stage = Stage.MAIN
    }

    when (stage) {
        Stage.DISCLOSURE -> DisclosureScreen(
            onUseAr = {
                prefs.arDisclosureAccepted = true
                prefs.arEnabled = true
                prefs.modeChosen = true
                arEnabled = true
                stage = Stage.MAIN
            },
            onUseCompass = { chooseCompass() }
        )

        Stage.MAIN -> PermissionGate(
            arEnabled = arEnabled,
            onUseCompassOnly = { chooseCompass() }
        ) {
            RadarScreen(
                arEnabled = arEnabled,
                prefs = prefs,
                onSetAr = { wantAr ->
                    if (wantAr && !prefs.arDisclosureAccepted) {
                        stage = Stage.DISCLOSURE
                    } else {
                        prefs.arEnabled = wantAr
                        arEnabled = wantAr
                    }
                }
            )
        }
    }
}

@Composable
private fun PermissionGate(
    arEnabled: Boolean,
    onUseCompassOnly: () -> Unit,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    var version by remember { mutableStateOf(0) }

    val required = remember(arEnabled) {
        if (arEnabled) {
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        }
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { version++ }

    fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    val ready = remember(version, arEnabled) {
        granted(Manifest.permission.ACCESS_FINE_LOCATION) &&
                (!arEnabled || granted(Manifest.permission.CAMERA))
    }

    LaunchedEffect(arEnabled) {
        if (!ready) launcher.launch(required)
    }

    if (ready) {
        content()
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B1B2B))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
    ) {
        Text(
            text = "Permissions needed",
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White
        )
        Text(
            text = if (arEnabled) {
                "Augmented Radar needs the camera and precise location for AR mode."
            } else {
                "Augmented Radar needs precise location to find the nearest radar and your distance to storms."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.85f)
        )
        Button(
            onClick = { launcher.launch(required) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Grant permissions")
        }
        OutlinedButton(
            onClick = {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Open app settings")
        }
        if (arEnabled) {
            OutlinedButton(
                onClick = onUseCompassOnly,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Use compass-only mode instead")
            }
        }
    }
}