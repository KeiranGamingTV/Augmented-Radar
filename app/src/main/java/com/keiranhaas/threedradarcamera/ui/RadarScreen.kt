package com.keiranhaas.threedradarcamera.ui

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.os.Debug
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.keiranhaas.threedradarcamera.alerts.Warning
import com.keiranhaas.threedradarcamera.alerts.WarningGeometry
import com.keiranhaas.threedradarcamera.alerts.WarningProximity
import com.keiranhaas.threedradarcamera.alerts.WarningRepository
import com.keiranhaas.threedradarcamera.ar.HeadingCalibration
import com.keiranhaas.threedradarcamera.ar.RadarMeshStatus
import com.keiranhaas.threedradarcamera.ar.RadarScene
import com.keiranhaas.threedradarcamera.ar.UserPose
import com.keiranhaas.threedradarcamera.location.DeviceLocation
import com.keiranhaas.threedradarcamera.location.GeoidCorrection
import com.keiranhaas.threedradarcamera.location.SensorPoseEffect
import com.keiranhaas.threedradarcamera.model.RadarVolume
import com.keiranhaas.threedradarcamera.network.RadarRepository
import com.keiranhaas.threedradarcamera.radar.Arrival
import com.keiranhaas.threedradarcamera.radar.ArrivalKind
import com.keiranhaas.threedradarcamera.radar.MotionVector
import com.keiranhaas.threedradarcamera.radar.ScanAge
import com.keiranhaas.threedradarcamera.radar.StormIndex
import com.keiranhaas.threedradarcamera.radar.StormLocator
import com.keiranhaas.threedradarcamera.radar.StormMotion
import com.keiranhaas.threedradarcamera.radar.StormTowerBuilder
import com.keiranhaas.threedradarcamera.radar.TowerZone
import com.keiranhaas.threedradarcamera.radar.SyntheticRadar
import com.keiranhaas.threedradarcamera.radar.TargetFix
import com.keiranhaas.threedradarcamera.settings.AppPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll

private const val REFRESH_INTERVAL_MILLIS = 120_000L

@Composable
fun RadarScreen(
    arEnabled: Boolean,
    prefs: AppPrefs,
    onSetAr: (Boolean) -> Unit
) {

    val context = LocalContext.current
    val appContext = context.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val repository = remember { RadarRepository() }
    val warningRepository = remember { WarningRepository() }
    val scope = rememberCoroutineScope()

    var radarVolume by remember { mutableStateOf<RadarVolume?>(null) }
    var previousVolume by remember { mutableStateOf<RadarVolume?>(null) }
    var scanKey by remember { mutableStateOf<String?>(null) }
    var refreshError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Locating nearest radar…") }
    var geospatialStatus by remember { mutableStateOf("Waiting for ARCore…") }
    var meshStatus by remember { mutableStateOf(RadarMeshStatus()) }
    var towersEnabled by remember { mutableStateOf(true) }
    var coresEnabled by remember { mutableStateOf(true) }
    var towerZone by remember { mutableStateOf<TowerZone?>(null) }
    var towerStatus by remember { mutableStateOf("Storm towers: waiting for a storm") }

    var minimumDbz by remember { mutableStateOf(5f) }
    var maximumRangeKm by remember { mutableStateOf(230f) }
    var hiddenElevations by remember { mutableStateOf(emptySet<Int>()) }
    var depthSupported by remember { mutableStateOf(false) }
    var depthOcclusionEnabled by remember { mutableStateOf(true) }
    var showControls by remember { mutableStateOf(true) }

    var headingOffset by remember { mutableStateOf(HeadingCalibration.clamp(prefs.headingOffsetDegrees)) }

    val poseState = remember { mutableStateOf<UserPose?>(null) }
    var poseText by remember { mutableStateOf("Waiting for location and compass…") }
    var nearestStorm by remember { mutableStateOf<TargetFix?>(null) }
    var radarFix by remember { mutableStateOf<TargetFix?>(null) }
    var motion by remember { mutableStateOf<MotionVector?>(null) }
    var arrival by remember { mutableStateOf<Arrival?>(null) }

    var warnings by remember { mutableStateOf<List<Warning>>(emptyList()) }
    var warningsLoaded by remember { mutableStateOf(false) }
    var warningsFailed by remember { mutableStateOf(false) }
    var warningProximity by remember { mutableStateOf<WarningProximity?>(null) }

    val nowMillis by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(15_000L)
        }
    }

    val stormIndex by produceState<StormIndex?>(null, radarVolume) {
        value = null
        val volume = radarVolume
        if (volume != null) {
            value = withContext(Dispatchers.Default) { StormLocator.build(volume) }
        }
    }

    SensorPoseEffect(enabled = !arEnabled) { poseState.value = it }

    LaunchedEffect(arEnabled) {
        poseState.value = null
    }

    LaunchedEffect(stormIndex) {
        towerZone = null
        val index = stormIndex ?: return@LaunchedEffect
        if (index.size == 0) return@LaunchedEffect

        val pose = snapshotFlow { poseState.value }.filterNotNull().first()
        towerZone = withContext(Dispatchers.Default) {
            StormTowerBuilder.zoneFor(index, pose.latitude, pose.longitude)
        }
    }

    LaunchedEffect(stormIndex, previousVolume) {
        motion = null
        val index = stormIndex ?: return@LaunchedEffect
        val before = previousVolume ?: return@LaunchedEffect
        val after = radarVolume ?: return@LaunchedEffect
        if (after.isSynthetic) return@LaunchedEffect

        val pose = snapshotFlow { poseState.value }.filterNotNull().first()
        motion = withContext(Dispatchers.Default) {
            val cell = StormMotion.nearestCell(index, pose.latitude, pose.longitude)
                ?: return@withContext null
            StormMotion.estimate(before, after, cell[0], cell[1])
        }
    }

    LaunchedEffect(stormIndex, motion, warnings) {
        while (true) {
            val pose = poseState.value
            val index = stormIndex

            warningProximity = if (pose == null) {
                null
            } else {
                WarningGeometry.mostRelevant(
                    warnings,
                    pose.latitude,
                    pose.longitude,
                    System.currentTimeMillis()
                )
            }

            poseText = if (pose == null) {
                "Waiting for location and compass…"
            } else {
                "Heading ±%.0f° • location ±%.0f m".format(
                    pose.headingAccuracyDegrees,
                    pose.horizontalAccuracyMeters
                )
            }

            if (pose == null || index == null) {
                nearestStorm = null
                radarFix = null
                arrival = null
            } else {
                val currentMotion = motion
                val result = withContext(Dispatchers.Default) {
                    val fix = StormLocator.nearestStorm(index, pose.latitude, pose.longitude)
                    val approach = currentMotion?.let {
                        StormMotion.arrival(index, it, pose.latitude, pose.longitude)
                    }
                    Pair(fix, approach)
                }
                nearestStorm = result.first
                arrival = result.second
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
        val parserWarnings = if (volume.parserWarnings.isEmpty()) {
            ""
        } else {
            " • ${volume.parserWarnings.size} parser warnings"
        }
        val label = if (volume.isSynthetic) "SYNTHETIC TEST DATA" else volume.radarId
        return "$label • ${volume.pointCount} gates • ${volume.sweeps.size} sweeps • $altitude$parserWarnings"
    }

    suspend fun fetchRadar(force: Boolean): Boolean {
        val location = withContext(Dispatchers.IO) {
            DeviceLocation.getCurrentLocation(context)
        } ?: throw IOException("Unable to determine device location")

        if (force) status = "Downloading latest radar volume…"
        val scan = repository.loadLatestScan(location, if (force) null else scanKey)
            ?: return false

        if (force) status = "Correcting radar altitude…"
        val volume = withContext(Dispatchers.IO) {
            GeoidCorrection.correctVolume(appContext, scan.volume)
        }

        val current = radarVolume
        if (
            current != null &&
            !current.isSynthetic &&
            current.radarId == volume.radarId &&
            current.generatedAtMillis == volume.generatedAtMillis
        ) {
            scanKey = scan.objectKey
            status = describe(current)
            return true
        }

        previousVolume = current?.takeIf {
            !it.isSynthetic &&
                    it.radarId == volume.radarId &&
                    it.generatedAtMillis < volume.generatedAtMillis
        }
        if (current == null || current.isSynthetic || current.radarId != volume.radarId) {
            hiddenElevations = emptySet()
        }

        radarVolume = volume
        scanKey = scan.objectKey
        status = describe(volume)
        return true
    }

    suspend fun refreshWarnings() {
        try {
            warnings = warningRepository.loadActiveWarnings()
            warningsLoaded = true
            warningsFailed = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            warningsFailed = true
        }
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
                fetchRadar(force = true)
                refreshError = null
            } catch (cancellation: CancellationException) {
                throw cancellation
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
                previousVolume = null
                radarVolume = volume
                status = describe(volume)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (exception: Exception) {
                status = "Synthetic error: " + (exception.message ?: exception.javaClass.simpleName)
            } finally {
                loading = false
            }
        }
    }

    fun setHeadingOffset(value: Float) {
        val clamped = HeadingCalibration.clamp(value)
        headingOffset = clamped
        prefs.headingOffsetDegrees = clamped
    }

    LaunchedEffect(Unit) {
        loadRadar()
    }

    LaunchedEffect(Unit) {
        refreshWarnings()
        while (true) {
            delay(REFRESH_INTERVAL_MILLIS)
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) continue

            refreshWarnings()

            if (loading || !hasLocationPermission() || radarVolume?.isSynthetic == true) continue
            loading = true
            try {
                fetchRadar(force = radarVolume == null)
                refreshError = null
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (exception: Exception) {
                refreshError = exception.message ?: exception.javaClass.simpleName
            } finally {
                loading = false
            }
        }
    }

    val compassOffset = if (arEnabled) headingOffset else 0f
    val scanVolume = radarVolume?.takeIf { !it.isSynthetic }
    val scanStale = scanVolume != null && ScanAge.isStale(nowMillis, scanVolume.generatedAtMillis)
    val memory = remember(nowMillis, radarVolume) { memoryLine() }

    Box(modifier = Modifier.fillMaxSize()) {

        if (arEnabled) {
            RadarScene(
                modifier = Modifier.fillMaxSize(),
                radarVolume = radarVolume,
                minimumDbz = minimumDbz,
                maximumRangeMeters = maximumRangeKm * 1_000f,
                hiddenElevations = hiddenElevations,
                depthOcclusionEnabled = depthOcclusionEnabled,
                headingOffsetDegrees = headingOffset,
                onGeospatialStatusChanged = { geospatialStatus = it },
                onMeshStatusChanged = { meshStatus = it },
                onDepthSupportChanged = { depthSupported = it },
                onUserPoseChanged = { poseState.value = it },
                towerZone = towerZone,
                towersEnabled = towersEnabled,
                coresEnabled = coresEnabled,
                onTowerStatusChanged = { towerStatus = it }
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0B1B2B)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "COMPASS-ONLY MODE\nHold the phone upright and turn until the red ! marker reaches the yellow pointer.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.padding(horizontal = 40.dp)
                )
            }
        }

        CompassBar(
            poseState = poseState,
            markers = buildList {
                val radar = radarFix
                if (radar != null && radar.distanceMeters > 500f && radarVolume?.isSynthetic != true) {
                    add(
                        CompassMarker(
                            HeadingCalibration.bearingWithOffset(radar.bearingDegrees, compassOffset),
                            "R",
                            Color(0xFFFFE066)
                        )
                    )
                }
                warningProximity?.takeIf { !it.inside }?.let {
                    add(
                        CompassMarker(
                            HeadingCalibration.bearingWithOffset(it.bearingDegrees, compassOffset),
                            "W",
                            Color(0xFFFFA726)
                        )
                    )
                }
                nearestStorm?.let {
                    add(
                        CompassMarker(
                            HeadingCalibration.bearingWithOffset(it.bearingDegrees, compassOffset),
                            "!",
                            Color(0xFFFF4D3D)
                        )
                    )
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
                warningProximity?.let { proximity ->
                    Surface(
                        color = if (proximity.inside) Color(0xFFB3261E) else Color(0xFF8A5A00)
                    ) {
                        Text(
                            text = warningBanner(proximity),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp)
                        )
                    }
                }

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
                scanVolume?.let { volume ->
                    val age = ScanAge.describe(nowMillis, volume.generatedAtMillis)
                    val note = when {
                        refreshError != null -> " • refresh failed: $refreshError"
                        scanStale -> " • data may be stale"
                        else -> " • refreshes every 2 min"
                    }
                    Text(
                        text = age + note,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (scanStale || refreshError != null) {
                            Color(0xFFFFB74D)
                        } else {
                            Color.White.copy(alpha = 0.80f)
                        }
                    )
                }
                Text(
                    text = if (arEnabled) geospatialStatus else poseText,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.80f)
                )
                if (arEnabled) {
                    Text(
                        text = meshSummary(meshStatus),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.80f)
                    )
                    Text(
                        text = towerStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.80f)
                    )
                }
                Text(
                    text = stormSummary(stormIndex, nearestStorm),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFFB3A8)
                )
                motionSummary(
                    index = stormIndex,
                    hasPrevious = previousVolume != null,
                    motion = motion,
                    arrival = arrival,
                    scanAgeMinutes = scanVolume?.let {
                        ScanAge.ageMinutes(nowMillis, it.generatedAtMillis)
                    } ?: 0L
                )?.let { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFFB3A8)
                    )
                }
                Text(
                    text = warningSummary(
                        loaded = warningsLoaded,
                        failed = warningsFailed,
                        hasPose = radarFix != null,
                        proximity = warningProximity
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.70f)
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
                Text(
                    text = memory,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.55f)
                )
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
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { showControls = !showControls }) {
                        Text(if (showControls) "Hide controls" else "Show controls")
                    }
                }

                if (showControls) {
                    if (arEnabled) {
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

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Storm towers (solid, interpolated)",
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = towersEnabled,
                                onCheckedChange = { towersEnabled = it }
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Highlight storm cores (45 dBZ+)",
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = coresEnabled,
                                enabled = towersEnabled,
                                onCheckedChange = { coresEnabled = it }
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Radar rotation: %+.0f°".format(headingOffset),
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = { setHeadingOffset(headingOffset - HeadingCalibration.STEP_DEGREES) }
                            ) { Text("◀") }
                            OutlinedButton(
                                onClick = { setHeadingOffset(headingOffset + HeadingCalibration.STEP_DEGREES) }
                            ) { Text("▶") }
                            TextButton(onClick = { setHeadingOffset(0f) }) { Text("Reset") }
                        }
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

                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onSetAr(!arEnabled) }
                    ) {
                        Text(if (arEnabled) "Switch to compass-only mode" else "Switch to AR camera")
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
    if (fix == null) return "Nearest storm: waiting for location…"

    val distance = if (fix.distanceMeters < 10_000f) {
        "%.1f km".format(fix.distanceMeters / 1000f)
    } else {
        "%.0f km".format(fix.distanceMeters / 1000f)
    }
    return "Nearest storm: $distance ${StormLocator.compassPoint(fix.bearingDegrees)} " +
            "(%03d°) • %.0f dBZ".format(fix.bearingDegrees.toInt(), fix.dbz)
}

private fun motionSummary(
    index: StormIndex?,
    hasPrevious: Boolean,
    motion: MotionVector?,
    arrival: Arrival?,
    scanAgeMinutes: Long
): String? {
    if (index == null || index.size == 0) return null
    if (!hasPrevious) return "Storm motion: waiting for a second scan"
    if (motion == null) return "Storm motion: unclear (weak match between scans)"

    val speed = motion.speedMetersPerSecond * 3.6f
    val heading = "Storm motion: toward ${StormLocator.compassPoint(motion.towardBearingDegrees)} " +
            "at %.0f km/h".format(speed)

    val detail = when (arrival?.kind) {
        ArrivalKind.OVERHEAD -> " • storm overhead"
        ArrivalKind.STATIONARY -> " • nearly stationary"
        ArrivalKind.MOVING_AWAY -> " • moving away from you"
        ArrivalKind.PASSING -> " • passes ~%.0f km %s of you".format(
            arrival.missMeters / 1000f,
            StormLocator.compassPoint(arrival.missBearingDegrees)
        )
        ArrivalKind.ARRIVING -> {
            val remaining = (arrival.minutes - scanAgeMinutes).roundToInt()
            if (remaining <= 0) " • arriving now" else " • reaches you in ~$remaining min"
        }
        else -> ""
    }
    return heading + detail
}

private fun warningBanner(proximity: WarningProximity): String {
    val until = if (proximity.warning.expiresMillis > 0L) {
        " until " + java.text.DateFormat
            .getTimeInstance(java.text.DateFormat.SHORT)
            .format(java.util.Date(proximity.warning.expiresMillis))
    } else {
        ""
    }
    return if (proximity.inside) {
        "${proximity.warning.event.uppercase()}: you are inside the warned area$until"
    } else {
        "${proximity.warning.event}: %.0f km %s of you$until".format(
            proximity.distanceMeters / 1000f,
            StormLocator.compassPoint(proximity.bearingDegrees)
        )
    }
}

private fun warningSummary(
    loaded: Boolean,
    failed: Boolean,
    hasPose: Boolean,
    proximity: WarningProximity?
): String = when {
    !loaded && failed -> "NWS warnings: unavailable, will retry"
    !loaded -> "NWS warnings: checking…"
    failed -> "NWS warnings: update failed, showing last known"
    proximity != null -> "NWS warnings: 1 within ${(WarningGeometry.NEAR_METERS / 1000f).toInt()} km"
    hasPose -> "NWS warnings: none within ${(WarningGeometry.NEAR_METERS / 1000f).toInt()} km"
    else -> "NWS warnings: waiting for location"
}

private fun memoryLine(): String {
    val runtime = Runtime.getRuntime()
    val javaMegabytes = (runtime.totalMemory() - runtime.freeMemory()) / 1_048_576L
    val nativeMegabytes = Debug.getNativeHeapAllocatedSize() / 1_048_576L
    return "Memory: Java $javaMegabytes MB • native $nativeMegabytes MB"
}