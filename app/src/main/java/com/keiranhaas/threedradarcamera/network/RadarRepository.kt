package com.keiranhaas.threedradarcamera.network

import com.keiranhaas.threedradarcamera.model.RadarSite
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import kotlin.math.*

class RadarRepository {

    private val client = OkHttpClient()

    companion object {

        private const val NWS_RADAR_STATIONS =
            "https://api.weather.gov/radar/stations"

        private const val NEXRAD_CHUNKS_BUCKET =
            "https://unidata-nexrad-level2-chunks.s3.amazonaws.com"

        private const val USER_AGENT =
            "AugmentedRadar/0.1 (Android)"
    }

    suspend fun findNearestRadar(
        latitude: Double,
        longitude: Double
    ): RadarSite? {

        val request = Request.Builder()
            .url(NWS_RADAR_STATIONS)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/geo+json")
            .build()

        val response = client.newCall(request).execute()

        if (!response.isSuccessful) {
            throw IllegalStateException(
                "NWS radar station request failed: ${response.code}"
            )
        }

        val body = response.body.string()
        val json = JSONObject(body)

        val features = json.getJSONArray("features")

        var nearest: RadarSite? = null
        var nearestDistance = Double.MAX_VALUE

        for (i in 0 until features.length()) {

            val feature = features.getJSONObject(i)

            val geometry = feature.getJSONObject("geometry")
            val coordinates = geometry.getJSONArray("coordinates")

            val stationLon = coordinates.getDouble(0)
            val stationLat = coordinates.getDouble(1)

            val properties = feature.getJSONObject("properties")

            val id = properties.optString("id")
            val name = properties.optString(
                "name",
                id
            )

            val elevation = properties.optDouble(
                "elevation",
                0.0
            )

            if (id.isBlank()) {
                continue
            }

            val distance = distanceMeters(
                latitude,
                longitude,
                stationLat,
                stationLon
            )

            if (distance < nearestDistance) {

                nearestDistance = distance

                nearest = RadarSite(
                    id = id,
                    name = name,
                    latitude = stationLat,
                    longitude = stationLon,
                    elevationMeters = elevation
                )
            }
        }

        return nearest
    }

    suspend fun downloadLatestVolume(
        radarId: String
    ): ByteArray {

        val volumePrefix = findLatestVolumePrefix(radarId)

        val chunkKeys = findChunkKeys(volumePrefix)

        if (chunkKeys.isEmpty()) {
            throw IllegalStateException(
                "No current Level II chunks found for $radarId"
            )
        }

        val chunks = ArrayList<ByteArray>()

        for (key in chunkKeys) {

            val url =
                "$NEXRAD_CHUNKS_BUCKET/${key}"

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()

            val response = client.newCall(request).execute()

            if (!response.isSuccessful) {
                continue
            }

            chunks += response.body.bytes()
        }

        if (chunks.isEmpty()) {
            throw IllegalStateException(
                "Unable to download Level II chunks"
            )
        }

        val totalSize = chunks.sumOf { it.size }

        val result = ByteArray(totalSize)

        var position = 0

        for (chunk in chunks) {
            chunk.copyInto(
                destination = result,
                destinationOffset = position
            )

            position += chunk.size
        }

        return result
    }

    private fun findLatestVolumePrefix(
        radarId: String
    ): String {

        val prefix =
            URLEncoder.encode(
                "$radarId/",
                "UTF-8"
            )

        val url =
            "$NEXRAD_CHUNKS_BUCKET/" +
                    "?list-type=2" +
                    "&delimiter=%2F" +
                    "&prefix=$prefix" +
                    "&max-keys=100"

        val xml = executeText(url)

        val prefixes = parseCommonPrefixes(xml)

        if (prefixes.isEmpty()) {
            throw IllegalStateException(
                "No radar volumes found for $radarId"
            )
        }

        return prefixes
            .sorted()
            .last()
    }

    private fun findChunkKeys(
        volumePrefix: String
    ): List<String> {

        val prefix =
            URLEncoder.encode(
                volumePrefix,
                "UTF-8"
            )

        val url =
            "$NEXRAD_CHUNKS_BUCKET/" +
                    "?list-type=2" +
                    "&prefix=$prefix" +
                    "&max-keys=100"

        val xml = executeText(url)

        return parseKeys(xml)
            .filter {
                it.endsWith("-S") ||
                        it.contains("-I") ||
                        it.endsWith("-E")
            }
            .sortedWith(
                compareBy(
                    { extractChunkNumber(it) },
                    { it }
                )
            )
    }

    private fun executeText(
        url: String
    ): String {

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()

        val response = client.newCall(request).execute()

        if (!response.isSuccessful) {
            throw IllegalStateException(
                "HTTP ${response.code} from $url"
            )
        }

        return response.body.string()
    }

    private fun parseCommonPrefixes(
        xml: String
    ): List<String> {

        val result = ArrayList<String>()

        val parser =
            XmlPullParserFactory
                .newInstance()
                .newPullParser()

        parser.setInput(
            ByteArrayInputStream(
                xml.toByteArray()
            ),
            "UTF-8"
        )

        var event = parser.eventType

        while (event != XmlPullParser.END_DOCUMENT) {

            if (
                event == XmlPullParser.START_TAG &&
                parser.name == "Prefix"
            ) {
                result += parser.nextText()
            }

            event = parser.next()
        }

        return result
    }

    private fun parseKeys(
        xml: String
    ): List<String> {

        val result = ArrayList<String>()

        val parser =
            XmlPullParserFactory
                .newInstance()
                .newPullParser()

        parser.setInput(
            ByteArrayInputStream(
                xml.toByteArray()
            ),
            "UTF-8"
        )

        var event = parser.eventType

        while (event != XmlPullParser.END_DOCUMENT) {

            if (
                event == XmlPullParser.START_TAG &&
                parser.name == "Key"
            ) {
                result += parser.nextText()
            }

            event = parser.next()
        }

        return result
    }

    private fun extractChunkNumber(
        key: String
    ): Int {

        val name =
            key.substringAfterLast('/')

        val match =
            Regex("""-(\d+)-(S|I\d*|E)$""")
                .find(name)

        return match
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: Int.MAX_VALUE
    }

    private fun distanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {

        val earthRadius = 6_371_000.0

        val dLat =
            Math.toRadians(lat2 - lat1)

        val dLon =
            Math.toRadians(lon2 - lon1)

        val a =
            sin(dLat / 2).pow(2) +
                    cos(Math.toRadians(lat1)) *
                    cos(Math.toRadians(lat2)) *
                    sin(dLon / 2).pow(2)

        return earthRadius *
                2.0 *
                atan2(
                    sqrt(a),
                    sqrt(1.0 - a)
                )
    }
}