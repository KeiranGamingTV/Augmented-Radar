package com.keiranhaas.threedradarcamera.ui

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.keiranhaas.threedradarcamera.ar.RadarMeshStatus
import com.keiranhaas.threedradarcamera.ar.RadarScene
import com.keiranhaas.threedradarcamera.location.DeviceLocation
import com.keiranhaas.threedradarcamera.location.GeoidCorrection
import com.keiranhaas.threedradarcamera.model.RadarVolume
import com.keiranhaas.threedradarcamera.network.RadarRepository
import com.keiranhaas.threedradarcamera.radar.SyntheticRadar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.keiranhaas.threedradarcamera.radar.StormIndex
import com.keiranhaas.threedradarcamera.radar.StormLocator
import com.keiranhaas.threedradarcamera.radar.TargetFix
import com.keiranhaas.threedradarcamera.ar.UserPose
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.statusBarsPadding

@Composable
fun RadarScreen() {

    val context = LocalContext.current
    val appContext = context.applicationContext
    val repository = remember { RadarRepository() }
    val scope = rememberCoroutineScope()

    var radarVolume by remember { mutableStateOf<RadarVolume?>(null) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Locating nearest radar…") }
    var geospatialStatus by remember { mutableStateOf("Waiting for ARCore…") }
    var meshStatus by remember { mutableStateOf(RadarMeshStatus()) }

    var minimumDbz by remember { mutableStateOf(5f) }
    var maximumRangeKm by remember { mutableStateOf(230f) }
    var hiddenElevations by remember { mutableStateOf(emptySet<Int>()) }
    var depthSupported by remember { mutableStateOf(false) }
    var depthOcclusionEnabled by remember { mutableStateOf(true) }


    val poseState = remember { mutableStateOf<UserPose?>(null) }
    var nearestStorm by remember { mutableStateOf<TargetFix?>(null) }
    var radarFix by remember { mutableStateOf<TargetFix?>(null) }

    val stormIndex by produceState<StormIndex?>(null, radarVolume) {
        value = null
        val volume = radarVolume
        if (volume != null) {
            value = withContext(Dispatchers.Default) { StormLocator.build(volume) }
        }
    }

    LaunchedEffect(stormIndex) {
        val index = stormIndex
        if (index == null) {
            nearestStorm = null
            radarFix = null
            return@LaunchedEffect
        }
        while (true) {
            val pose = poseState.value
            if (pose == null) {
                nearestStorm = null
                radarFix = null
            } else {
                nearestStorm = withContext(Dispatchers.Default) {
                    StormLocator.nearestStorm(index, pose.latitude, pose.longitude)
                }
                radarFix = StormLocator.radarFix(index, pose.latitude, pose.longitude)
            }
            delay(1000)
        }
    }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    fun describe(volume: RadarVolume): String {
        val altitude = when {
            volume.isSynthetic -> "anchored below camera"
            volume.geoidCorrected -> "geoid corrected"
            else -> "no geoid correction (±30 m vertical)"
        }
        val warnings = if (volume.parserWarnings.isEmpty()) {
            ""
        } else {
            " • ${volume.parserWarnings.size} parser warnings"
        }
        val label = if (volume.isSynthetic) "SYNTHETIC TEST DATA" else volume.radarId
        return "$label • ${volume.pointCount} gates • ${volume.sweeps.size} sweeps • $altitude$warnings"
    }

    fun loadRadar() {
        if (loading) return
        if (!hasLocationPermission()) {
            status = "Precise location permission is required"
            return
        }

        loading = true
        status = "Finding nearest NEXRAD radar…"

        scope.launch {
            try {
                val location = withContext(Dispatchers.IO) {
                    DeviceLocation.getCurrentLocation(context)
                }
                if (location == null) {
                    status = "Unable to determine device location"
                    return@launch
                }

                status = "Downloading latest radar volume…"
                val parsed = repository.loadNearestRadarVolume(location)

                status = "Correcting radar altitude…"
                val volume = withContext(Dispatchers.IO) {
                    GeoidCorrection.correctVolume(appContext, parsed)
                }

                hiddenElevations = emptySet()
                radarVolume = volume
                status = describe(volume)
            } catch (exception: Exception) {
                status = "Radar error: " + (exception.message ?: exception.javaClass.simpleName)
            } finally {
                loading = false
            }
        }
    }

    fun loadSynthetic() {
        if (loading) return
        if (!hasLocationPermission()) {
            status = "Precise location permission is required"
            return
        }

        loading = true
        status = "Building synthetic test volume…"

        scope.launch {
            try {
                val location = withContext(Dispatchers.IO) {
                    DeviceLocation.getCurrentLocation(context)
                }
                if (location == null) {
                    status = "Unable to determine device location"
                    return@launch
                }

                val volume = withContext(Dispatchers.Default) {
                    SyntheticRadar.create(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        groundAltitudeMeters = mslAltitude(location),
                        anchorAltitudeMeters = location.altitude,
                        altitudeIsEllipsoidal = true
                    )
                }

                hiddenElevations = emptySet()
                radarVolume = volume
                status = describe(volume)
            } catch (exception: Exception) {
                status = "Synthetic error: " + (exception.message ?: exception.javaClass.simpleName)
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadRadar()
    }

    Box(modifier = Modifier.fillMaxSize()) {

        RadarScene(
            modifier = Modifier.fillMaxSize(),
            radarVolume = radarVolume,
            minimumDbz = minimumDbz,
            maximumRangeMeters = maximumRangeKm * 1_000f,
            hiddenElevations = hiddenElevations,
            depthOcclusionEnabled = depthOcclusionEnabled,
            onGeospatialStatusChanged = { geospatialStatus = it },
            onMeshStatusChanged = { meshStatus = it },
            onDepthSupportChanged = { depthSupported = it },
            onUserPoseChanged = { poseState.value = it }
        )


        CompassBar(
            poseState = poseState,
            markers = buildList {
                val radar = radarFix
                if (radar != null && radar.distanceMeters > 500f && radarVolume?.isSynthetic != true) {
                    add(CompassMarker(radar.bearingDegrees, "R", Color(0xFFFFE066)))
                }
                nearestStorm?.let {
                    add(CompassMarker(it.bearingDegrees, "!", Color(0xFFFF4D3D)))
                }
            },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 4.dp, start = 16.dp, end = 16.dp)
        )

        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 84.dp, start = 16.dp, end = 16.dp),
            color = Color.Black.copy(alpha = 0.72f),
            tonalElevation = 4.dp
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    text = geospatialStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.80f)
                )
                Text(
                    text = meshSummary(meshStatus),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.80f)
                )
                Text(
                    text = stormSummary(stormIndex, nearestStorm),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFFB3A8)
                )
                radarVolume?.let { volume ->
                    Text(
                        text = "${volume.radarId} • " +
                            "%.4f, %.4f • anchor %.0f m".format(
                                volume.radarLatitude,
                                volume.radarLongitude,
                                volume.anchorAltitudeMeters
                            ),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.70f)
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp),
            color = Color.Black.copy(alpha = 0.72f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val layers = meshStatus.mesh?.layers.orEmpty()
                if (layers.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        layers.forEach { layer ->
                            val visible = layer.elevationNumber !in hiddenElevations
                            FilterChip(
                                selected = layer.rendered && visible,
                                enabled = layer.rendered,
                                onClick = {
                                    hiddenElevations = if (visible) {
                                        hiddenElevations + layer.elevationNumber
                                    } else {
                                        hiddenElevations - layer.elevationNumber
                                    }
                                },
                                label = { Text("%.1f°".format(layer.elevationDegrees)) }
                            )
                        }
                    }
                }

                Text(
                    text = "Minimum reflectivity: ${minimumDbz.toInt()} dBZ",
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = minimumDbz,
                    onValueChange = { minimumDbz = it },
                    valueRange = 5f..60f,
                    steps = 10
                )

                Text(
                    text = "Maximum range: ${maximumRangeKm.toInt()} km",
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall
                )
                Slider(
                    value = maximumRangeKm,
                    onValueChange = { maximumRangeKm = it },
                    valueRange = 25f..230f,
                    steps = 40
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (depthSupported) {
                            "Depth occlusion"
                        } else {
                            "Depth occlusion (not supported)"
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = depthOcclusionEnabled && depthSupported,
                        enabled = depthSupported,
                        onCheckedChange = { depthOcclusionEnabled = it }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !loading,
                        modifier = Modifier.weight(1f),
                        onClick = { loadRadar() }
                    ) {
                        Text(if (loading) "Loading…" else "Reload Radar")
                    }
                    OutlinedButton(
                        enabled = !loading,
                        modifier = Modifier.weight(1f),
                        onClick = { loadSynthetic() }
                    ) {
                        Text("Test Volume")
                    }
                }
            }
        }
    }
}

private fun meshSummary(meshStatus: RadarMeshStatus): String {
    meshStatus.error?.let { return "Mesh error: $it" }
    val mesh = meshStatus.mesh ?: return if (meshStatus.building) "Building mesh…" else "No mesh"
    val drawn = mesh.layers.count { it.rendered }
    val building = if (meshStatus.building) " • rebuilding…" else ""
    val omitted = mesh.omittedElevationNumbers
    val omittedText = if (omitted.isEmpty()) {
        ""
    } else {
        " • ${omitted.size} upper tilts omitted (triangle budget)"
    }
    return "$drawn/${mesh.layers.size} tilts • " +
        "%,d triangles • %d ms".format(mesh.triangleCount, meshStatus.buildMillis) +
        omittedText + building
}

private fun mslAltitude(location: Location): Double {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude()) {
        return location.mslAltitudeMeters
    }
    return location.altitude
}


private fun stormSummary(index: StormIndex?, fix: TargetFix?): String {
    if (index == null) return "Locating storms…"
    if (index.size == 0) {
        return "No storms ≥ ${StormLocator.STORM_DBZ.toInt()} dBZ in this volume"
    }
    if (fix == null) return "Nearest storm: waiting for Earth tracking…"

    val distance = if (fix.distanceMeters < 10_000f) {
        "%.1f km".format(fix.distanceMeters / 1000f)
    } else {
        "%.0f km".format(fix.distanceMeters / 1000f)
    }
    return "Nearest storm: $distance ${StormLocator.compassPoint(fix.bearingDegrees)} " +
            "(%03d°) • %.0f dBZ".format(fix.bearingDegrees.toInt(), fix.dbz)
}