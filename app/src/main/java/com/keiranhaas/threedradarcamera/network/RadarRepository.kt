package com.keiranhaas.threedradarcamera.network

import android.location.Location
import com.keiranhaas.threedradarcamera.model.RadarVolume
import com.keiranhaas.threedradarcamera.radar.NexradLevel2Parser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import android.util.Xml
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class RadarRepository(
    private val httpClient: OkHttpClient = OkHttpClient(),
    private val parser: NexradLevel2Parser = NexradLevel2Parser()
) {

    companion object {
        private const val NWS_RADAR_STATIONS_URL =
            "https://api.weather.gov/radar/stations"

        private const val NEXRAD_BUCKET =
            "https://unidata-nexrad-level2.s3.amazonaws.com/"

        private const val USER_AGENT =
            "AugmentedRadar/0.1.0 (Android)"
    }

    suspend fun loadNearestRadarVolume(
        location: Location
    ): RadarVolume =
        withContext(Dispatchers.IO) {

            val stations =
                loadRadarStations()

            if (stations.isEmpty()) {
                throw IOException(
                    "NWS returned no radar stations"
                )
            }

            val nearest =
                stations.minByOrNull { station ->

                    distanceMeters(
                        latitude1 =
                            location.latitude,
                        longitude1 =
                            location.longitude,
                        latitude2 =
                            station.latitude,
                        longitude2 =
                            station.longitude
                    )
                }
                    ?: throw IOException(
                        "Unable to determine nearest radar"
                    )

            val objectKey =
                findLatestVolumeKey(
                    nearest.id
                )

            val data =
                downloadObject(
                    objectKey
                )

            parser.parse(data)
        }

    private fun loadRadarStations():
        List<RadarStation> {

        val request =
            Request.Builder()
                .url(NWS_RADAR_STATIONS_URL)
                .header(
                    "User-Agent",
                    USER_AGENT
                )
                .header(
                    "Accept",
                    "application/geo+json"
                )
                .build()

        httpClient
            .newCall(request)
            .execute()
            .use { response ->

                if (!response.isSuccessful) {
                    throw IOException(
                        "NWS radar request failed: " +
                            response.code
                    )
                }

                val body =
                    response.body?.string()
                        ?: throw IOException(
                            "NWS returned an empty response"
                        )

                val root =
                    JSONObject(body)

                val features =
                    root.optJSONArray("features")
                        ?: return emptyList()

                val stations =
                    ArrayList<RadarStation>(
                        features.length()
                    )

                for (
                    index in 0 until features.length()
                ) {

                    val feature =
                        features.optJSONObject(index)
                            ?: continue

                    val properties =
                        feature.optJSONObject(
                            "properties"
                        )
                            ?: continue

                    val geometry =
                        feature.optJSONObject(
                            "geometry"
                        )
                            ?: continue

                    val coordinates =
                        geometry.optJSONArray(
                            "coordinates"
                        )
                            ?: continue

                    if (coordinates.length() < 2) {
                        continue
                    }

                    val longitude =
                        coordinates.optDouble(0)

                    val latitude =
                        coordinates.optDouble(1)

                    if (
                        longitude.isNaN() ||
                        latitude.isNaN()
                    ) {
                        continue
                    }

                    val id =
                        properties.optString(
                            "id"
                        )
                            .ifBlank {
                                feature.optString("id")
                            }
                            .trim()

                    if (id.isBlank()) {
                        continue
                    }

                    val name =
                        properties.optString(
                            "name",
                            id
                        )

                    stations +=
                        RadarStation(
                            id = id,
                            name = name,
                            latitude = latitude,
                            longitude = longitude
                        )
                }

                return stations
            }
    }

    private fun findLatestVolumeKey(
        radarId: String
    ): String {

        val today =
            Instant.now()
                .atZone(ZoneOffset.UTC)
                .toLocalDate()

        /*
         * A scan may be missing from the current UTC date
         * around midnight, so search today and the previous
         * two days.
         */
        for (daysAgo in 0..2) {

            val date =
                today.minusDays(
                    daysAgo.toLong()
                )

            val dateString =
                DateTimeFormatter
                    .ofPattern("yyyy/MM/dd")
                    .format(date)

            val prefix =
                "$dateString/$radarId/"

            val key =
                findLatestKeyForPrefix(
                    prefix
                )

            if (key != null) {
                return key
            }
        }

        throw IOException(
            "No recent NEXRAD volume found for $radarId"
        )
    }

    private fun findLatestKeyForPrefix(
        prefix: String
    ): String? {

        val url =
            NEXRAD_BUCKET +
                "?list-type=2&prefix=" +
                encodeQueryValue(prefix)

        val request =
            Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    USER_AGENT
                )
                .build()

        httpClient
            .newCall(request)
            .execute()
            .use { response ->

                if (!response.isSuccessful) {
                    throw IOException(
                        "NEXRAD listing failed: " +
                            response.code
                    )
                }

                val body =
                    response.body?.byteStream()
                        ?: return null

                val parser =
                    Xml.newPullParser()

                parser.setInput(
                    body,
                    "UTF-8"
                )

                var latestKey: String? = null
                var latestTimestamp: String? = null

                var event =
                    parser.eventType

                while (
                    event != XmlPullParser.END_DOCUMENT
                ) {

                    if (
                        event ==
                        XmlPullParser.START_TAG
                    ) {

                        when (parser.name) {

                            "Key" -> {

                                val key =
                                    parser.nextText()

                                if (
                                    key.endsWith("_V06") ||
                                    key.contains(
                                        "_V06."
                                    )
                                ) {

                                    if (
                                        latestKey == null
                                    ) {
                                        latestKey =
                                            key
                                    }
                                }
                            }

                            "LastModified" -> {

                                val timestamp =
                                    parser.nextText()

                                /*
                                 * The Key tag occurs before
                                 * LastModified in S3 listings.
                                 *
                                 * We store the timestamp and
                                 * compare once the corresponding
                                 * key is known.
                                 */
                                if (
                                    latestTimestamp == null
                                ) {
                                    latestTimestamp =
                                        timestamp
                                }
                            }
                        }
                    }

                    event =
                        parser.next()
                }

                /*
                 * The simple parser above is sufficient for
                 * the current S3 response because keys are
                 * lexicographically time ordered within a
                 * radar/date prefix.
                 *
                 * Select the newest V06 object explicitly
                 * below by using the filename timestamp.
                 */
                return findNewestV06Key(
                    prefix
                )
            }
    }

    private fun findNewestV06Key(
        prefix: String
    ): String? {

        val url =
            NEXRAD_BUCKET +
                "?list-type=2&prefix=" +
                encodeQueryValue(prefix)

        val request =
            Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    USER_AGENT
                )
                .build()

        httpClient
            .newCall(request)
            .execute()
            .use { response ->

                if (!response.isSuccessful) {
                    return null
                }

                val body =
                    response.body?.byteStream()
                        ?: return null

                val parser =
                    Xml.newPullParser()

                parser.setInput(
                    body,
                    "UTF-8"
                )

                var newestKey: String? = null
                var newestFilename: String? = null

                var event =
                    parser.eventType

                while (
                    event != XmlPullParser.END_DOCUMENT
                ) {

                    if (
                        event ==
                        XmlPullParser.START_TAG &&
                        parser.name == "Key"
                    ) {

                        val key =
                            parser.nextText()

                        if (
                            key.endsWith("_V06")
                        ) {

                            val filename =
                                key.substringAfterLast(
                                    '/'
                                )

                            if (
                                newestFilename == null ||
                                filename >
                                newestFilename
                            ) {

                                newestFilename =
                                    filename

                                newestKey =
                                    key
                            }
                        }
                    }

                    event =
                        parser.next()
                }

                return newestKey
            }
    }

    private fun downloadObject(
        key: String
    ): ByteArray {

        val url =
            NEXRAD_BUCKET +
                key.split("/")
                    .joinToString("/") {
                        encodePathSegment(it)
                    }

        val request =
            Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    USER_AGENT
                )
                .build()

        httpClient
            .newCall(request)
            .execute()
            .use { response ->

                if (!response.isSuccessful) {
                    throw IOException(
                        "NEXRAD download failed: " +
                            response.code
                    )
                }

                return response.body
                    ?.bytes()
                    ?: throw IOException(
                        "NEXRAD returned an empty file"
                    )
            }
    }

    private fun encodeQueryValue(
        value: String
    ): String {

        return java.net.URLEncoder
            .encode(
                value,
                Charsets.UTF_8.name()
            )
            .replace("+", "%20")
    }

    private fun encodePathSegment(
        value: String
    ): String {

        return java.net.URLEncoder
            .encode(
                value,
                Charsets.UTF_8.name()
            )
            .replace("+", "%20")
    }

    private fun distanceMeters(
        latitude1: Double,
        longitude1: Double,
        latitude2: Double,
        longitude2: Double
    ): Double {

        val results =
            FloatArray(1)

        Location.distanceBetween(
            latitude1,
            longitude1,
            latitude2,
            longitude2,
            results
        )

        return results[0].toDouble()
    }

    private data class RadarStation(
        val id: String,
        val name: String,
        val latitude: Double,
        val longitude: Double
    )
}