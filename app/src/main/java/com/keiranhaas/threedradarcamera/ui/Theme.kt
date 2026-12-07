package com.keiranhaas.threedradarcamera.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val RadarColors =
    darkColorScheme()

@Composable
fun AugmentedRadarTheme(
    content: @Composable () -> Unit
) {

    MaterialTheme(
        colorScheme = RadarColors,
        content = content
    )
}