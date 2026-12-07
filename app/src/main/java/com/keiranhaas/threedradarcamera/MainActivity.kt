package com.keiranhaas.threedradarcamera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.keiranhaas.threedradarcamera.ui.RadarScreen
import com.keiranhaas.threedradarcamera.ui.theme.AugmentedRadarTheme

class MainActivity : ComponentActivity() {

    private val permissionLauncher =
        registerForActivityResult(
            ActivityResultContracts
                .RequestMultiplePermissions()
        ) {
            showApp()
        }

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(savedInstanceState)

        if (
            hasPermission(
                Manifest.permission.CAMERA
            ) &&
            hasPermission(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        ) {
            showApp()
        } else {

            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.CAMERA,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun showApp() {

        setContent {

            AugmentedRadarTheme {

                RadarScreen()
            }
        }
    }

    private fun hasPermission(
        permission: String
    ): Boolean {

        return ContextCompat.checkSelfPermission(
            this,
            permission
        ) == PackageManager.PERMISSION_GRANTED
    }
}