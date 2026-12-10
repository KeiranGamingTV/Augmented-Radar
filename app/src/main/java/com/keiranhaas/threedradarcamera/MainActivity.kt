package com.keiranhaas.threedradarcamera

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.keiranhaas.threedradarcamera.ui.AppRoot
import com.keiranhaas.threedradarcamera.ui.AugmentedRadarTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            AugmentedRadarTheme {
                AppRoot()
            }
        }
    }
}