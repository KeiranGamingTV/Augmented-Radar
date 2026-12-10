package com.keiranhaas.threedradarcamera.alerts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.OffsetDateTime

class WarningRepository(
    private val httpClient: OkHttpClient = OkHttpClient()
) {

    private companion object {
        const val URL =
            "https://api.weather.gov/alerts/active" +
                    "?event=Tornado%20Warning,Severe%20Thunderstorm%20Warning,Flash%20Flood%20Warning"

        const val USER_AGENT = "AugmentedRadar/0.1.0 (Android)"
    }

    suspend fun loadActiveWarnings(): List<Warning> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(URL)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/geo+json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("NWS alerts request failed: " + response.code)
                }
                val body = response.body?.string()
                    ?: throw IOException("NWS returned an empty alerts response")
                parse(body)
            }
        }

    private fun parse(body: String): List<Warning> {
        val features = JSONObject(body).optJSONArray("features") ?: return emptyList()
        val warnings = ArrayList<Warning>()

        for (index in 0 until features.length()) {
            val feature = features.optJSONObject(index) ?: continue
            val properties = feature.optJSONObject("properties") ?: continue

            val event = properties.optString("event")
            if (WarningGeometry.severity(event) == 0) continue

            val geometry = feature.optJSONObject("geometry") ?: continue
            val rings = readRings(geometry)
            if (rings.isEmpty()) continue

            warnings += Warning(
                event = event,
                headline = properties.optString("headline", event),
                expiresMillis = parseTime(properties.optString("expires")),
                rings = rings
            )
        }
        return warnings
    }

    private fun readRings(geometry: JSONObject): List<DoubleArray> {
        val coordinates = geometry.optJSONArray("coordinates") ?: return emptyList()
        val rings = ArrayList<DoubleArray>()

        when (geometry.optString("type")) {
            "Polygon" -> addPolygon(coordinates, rings)
            "MultiPolygon" -> {
                for (i in 0 until coordinates.length()) {
                    coordinates.optJSONArray(i)?.let { addPolygon(it, rings) }
                }
            }
        }
        return rings
    }

    private fun addPolygon(polygon: JSONArray, rings: MutableList<DoubleArray>) {
        for (r in 0 until polygon.length()) {
            val ring = polygon.optJSONArray(r) ?: continue
            val flat = DoubleArray(ring.length() * 2)
            var count = 0

            for (p in 0 until ring.length()) {
                val point = ring.optJSONArray(p) ?: continue
                if (point.length() < 2) continue
                val longitude = point.optDouble(0)
                val latitude = point.optDouble(1)
                if (longitude.isNaN() || latitude.isNaN()) continue
                flat[count * 2] = longitude
                flat[count * 2 + 1] = latitude
                count++
            }

            if (count >= 3) rings += flat.copyOf(count * 2)
        }
    }

    private fun parseTime(value: String): Long =
        try {
            OffsetDateTime.parse(value).toInstant().toEpochMilli()
        } catch (_: Exception) {
            0L
        }
}