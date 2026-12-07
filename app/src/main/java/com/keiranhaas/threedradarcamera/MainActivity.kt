package com.keiranhaas.threedradarcamera

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.keiranhaas.threedradarcamera.location.DeviceLocation
import com.keiranhaas.threedradarcamera.network.RadarRepository
import com.keiranhaas.threedradarcamera.radar.NexradLevel2Parser
import com.keiranhaas.threedradarcamera.ui.AugmentedRadarTheme
import com.keiranhaas.threedradarcamera.ui.RadarScreen

class MainActivity : ComponentActivity() {

    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            // RadarScreen handles unavailable location.
        }

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(savedInstanceState)

        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )

        setContent {

            AugmentedRadarTheme {

                val location =
                    remember {
                        DeviceLocation(
                            applicationContext
                        )
                    }

                val repository =
                    remember {
                        RadarRepository()
                    }

                val parser =
                    remember {
                        NexradLevel2Parser()
                    }

                RadarScreen(
                    locationProvider = location,
                    repository = repository,
                    parser = parser
                )
            }
        }
    }
}