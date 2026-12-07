package com.keiranhaas.threedradarcamera.radar

import io.github.sceneview.math.Color

data class ReflectivityBand(
    val minimumDbz: Float,
    val maximumDbz: Float,
    val label: String,
    val color: Color,
    val volumeOpacity: Float
) {
    val volumeColor: Color
        get() = Color(color.x, color.y, color.z, volumeOpacity)
}

object ReflectivityPalette {

    val bands = listOf(
        ReflectivityBand(
            -30f, 5f, "Below 5",
            Color(0.0f, 0.0f, 0.0f, 0.0f),
            0.0f
        ),
        ReflectivityBand(
            5f, 10f, "5–10 dBZ",
            Color(0.35f, 0.75f, 1.0f, 0.85f),
            0.06f
        ),
        ReflectivityBand(
            10f, 20f, "10–20 dBZ",
            Color(0.10f, 0.40f, 1.0f, 0.90f),
            0.09f
        ),
        ReflectivityBand(
            20f, 30f, "20–30 dBZ",
            Color(0.10f, 0.85f, 0.25f, 0.90f),
            0.14f
        ),
        ReflectivityBand(
            30f, 40f, "30–40 dBZ",
            Color(0.95f, 0.95f, 0.10f, 0.92f),
            0.22f
        ),
        ReflectivityBand(
            40f, 50f, "40–50 dBZ",
            Color(1.0f, 0.50f, 0.05f, 0.95f),
            0.32f
        ),
        ReflectivityBand(
            50f, 60f, "50–60 dBZ",
            Color(1.0f, 0.10f, 0.08f, 0.98f),
            0.45f
        ),
        ReflectivityBand(
            60f, 70f, "60–70 dBZ",
            Color(0.90f, 0.10f, 0.90f, 1.0f),
            0.60f
        ),
        ReflectivityBand(
            70f, 100f, "70+ dBZ",
            Color(1.0f, 1.0f, 1.0f, 1.0f),
            0.75f
        )
    )

    fun bandIndex(dbz: Float): Int {
        return bands.indexOfFirst {
            dbz >= it.minimumDbz &&
                dbz < it.maximumDbz
        }.let { index ->
            if (index < 0) {
                if (dbz >= 100f) bands.lastIndex else 0
            } else {
                index
            }
        }
    }

    fun band(dbz: Float): ReflectivityBand {
        return bands[bandIndex(dbz)]
    }
}