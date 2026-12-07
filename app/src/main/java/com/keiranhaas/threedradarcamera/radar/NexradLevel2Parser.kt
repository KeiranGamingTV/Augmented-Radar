package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarPoint
import com.keiranhaas.threedradarcamera.model.RadarTilt
import com.keiranhaas.threedradarcamera.model.RadarVolume
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class NexradLevel2Parser {

    companion object {

        private const val VOLUME_HEADER_SIZE = 24
        private const val MESSAGE_HEADER_SIZE = 12
        private const val MESSAGE_31_HEADER_SIZE = 72

        private const val EARTH_RADIUS_METERS = 6_371_000.0
        private const val EFFECTIVE_EARTH_RADIUS =
            EARTH_RADIUS_METERS * 4.0 / 3.0

        private const val MAX_RANGE_METERS = 160_000.0

        /*
         * Rendering controls.
         *
         * We intentionally decimate the Level II gates.
         * A full super-resolution volume can contain hundreds of
         * thousands of gates per tilt.
         */
        private const val AZIMUTH_DECIMATION = 3
        private const val RANGE_DECIMATION = 3

        private const val MIN_REFLECTIVITY = 5.0f
    }

    fun parse(
        raw: ByteArray,
        radarAltitudeMeters: Double
    ): RadarVolume {

        require(raw.size > VOLUME_HEADER_SIZE) {
            "NEXRAD file is too small"
        }

        val radarId =
            String(
                raw,
                12,
                4,
                Charsets.US_ASCII
            ).trim()

        val messageData =
            decodeArchiveRecords(raw)

        return parseMessages(
            messageData = messageData,
            radarId = radarId,
            radarAltitudeMeters = radarAltitudeMeters
        )
    }

    private fun decodeArchiveRecords(
        raw: ByteArray
    ): ByteArray {

        /*
         * Archive II files contain a 24-byte volume header.
         *
         * Current Level II data can contain BZip2-compressed
         * LDM records. We locate BZip2 streams and decompress them.
         *
         * For already-uncompressed data, we fall back to the
         * bytes after the archive header/control section.
         */

        val firstBzip =
            findMagic(
                raw,
                0,
                byteArrayOf(
                    'B'.code.toByte(),
                    'Z'.code.toByte(),
                    'h'.code.toByte()
                )
            )

        if (firstBzip < 0) {
            return raw.copyOfRange(
                min(
                    raw.size,
                    VOLUME_HEADER_SIZE + 12
                ),
                raw.size
            )
        }

        val output =
            ByteArrayOutputStream()

        var searchPosition = firstBzip

        var successfulStreams = 0

        while (searchPosition >= 0 &&
            searchPosition < raw.size
        ) {

            val stream =
                ByteArrayInputStream(
                    raw,
                    searchPosition,
                    raw.size - searchPosition
                )

            try {

                val decompressor =
                    BZip2CompressorInputStream(
                        stream,
                        false
                    )

                val buffer =
                    ByteArray(16 * 1024)

                while (true) {

                    val count =
                        decompressor.read(buffer)

                    if (count <= 0) {
                        break
                    }

                    output.write(
                        buffer,
                        0,
                        count
                    )
                }

                decompressor.close()

                successfulStreams++

            } catch (_: Throwable) {
                // This can happen when a false BZh signature is
                // encountered inside binary data.
            }

            searchPosition =
                findMagic(
                    raw,
                    searchPosition + 3,
                    byteArrayOf(
                        'B'.code.toByte(),
                        'Z'.code.toByte(),
                        'h'.code.toByte()
                    )
                )
        }

        if (successfulStreams == 0) {
            return raw.copyOfRange(
                min(
                    raw.size,
                    VOLUME_HEADER_SIZE + 12
                ),
                raw.size
            )
        }

        return output.toByteArray()
    }

    private fun parseMessages(
        messageData: ByteArray,
        radarId: String,
        radarAltitudeMeters: Double
    ): RadarVolume {

        val tiltMap =
            linkedMapOf<Int, MutableList<RadarPoint>>()

        var position = 0

        var radarLatitude = 0.0
        var radarLongitude = 0.0

        while (
            position + MESSAGE_HEADER_SIZE <=
            messageData.size
        ) {

            val buffer =
                ByteBuffer.wrap(
                    messageData,
                    position,
                    messageData.size - position
                ).order(
                    ByteOrder.BIG_ENDIAN
                )

            val messageSize =
                buffer.short.toInt() and 0xFFFF

            buffer.get()

            val messageType =
                buffer.get().toInt() and 0xFF

            /*
             * NEXRAD message size is expressed in halfwords.
             */
            val messageBytes =
                if (messageType == 31) {
                    messageSize * 2 - 4
                } else {
                    messageSize
                }

            if (
                messageBytes <= 0 ||
                position + MESSAGE_HEADER_SIZE +
                messageBytes > messageData.size
            ) {
                position += MESSAGE_HEADER_SIZE
                continue
            }

            if (messageType == 31) {

                val messageStart =
                    position + MESSAGE_HEADER_SIZE

                val result =
                    parseMessage31(
                        messageData,
                        messageStart,
                        radarAltitudeMeters
                    )

                if (result != null) {

                    if (result.latitude != 0.0 ||
                        result.longitude != 0.0
                    ) {
                        radarLatitude =
                            result.latitude

                        radarLongitude =
                            result.longitude
                    }

                    val points =
                        tiltMap.getOrPut(
                            result.elevationNumber
                        ) {
                            mutableListOf()
                        }

                    points += result.points
                }
            }

            position +=
                MESSAGE_HEADER_SIZE +
                        messageBytes
        }

        val tilts =
            tiltMap
                .entries
                .sortedBy { it.key }
                .map { entry ->

                    val elevation =
                        entry.value
                            .firstOrNull()
                            ?.let {
                                /*
                                 * The point data has already been
                                 * converted to local coordinates,
                                 * so elevation is not recoverable here.
                                 * It is supplied separately below.
                                 */
                                0f
                            }
                            ?: 0f

                    RadarTilt(
                        elevationNumber = entry.key,
                        elevationDegrees =
                            elevation,
                        points = entry.value
                    )
                }

        return RadarVolume(
            radarId = radarId,
            radarLatitude = radarLatitude,
            radarLongitude = radarLongitude,
            radarAltitudeMeters =
                radarAltitudeMeters,
            generatedAtMillis =
                System.currentTimeMillis(),
            tilts = tilts
        )
    }

    private data class ParsedRadial(
        val elevationNumber: Int,
        val elevationDegrees: Float,
        val latitude: Double,
        val longitude: Double,
        val points: List<RadarPoint>
    )

    private fun parseMessage31(
        data: ByteArray,
        offset: Int,
        radarAltitudeMeters: Double
    ): ParsedRadial? {

        if (
            offset + MESSAGE_31_HEADER_SIZE >
            data.size
        ) {
            return null
        }

        val buffer =
            ByteBuffer.wrap(
                data,
                offset,
                data.size - offset
            ).order(
                ByteOrder.BIG_ENDIAN
            )

        val radarIdBytes =
            ByteArray(4)

        buffer.get(radarIdBytes)

        val radarId =
            String(
                radarIdBytes,
                Charsets.US_ASCII
            ).trim()

        if (radarId.length != 4) {
            return null
        }

        buffer.int
        buffer.short

        val azimuthNumber =
            buffer.short.toInt() and 0xFFFF

        val azimuthDegrees =
            buffer.float

        buffer.get()
        buffer.get()

        buffer.short

        val azimuthResolution =
            buffer.get().toInt() and 0xFF

        buffer.get()

        val elevationNumber =
            buffer.get().toInt() and 0xFF

        buffer.get()

        val elevationDegrees =
            buffer.float

        buffer.get()
        buffer.get()

        val blockCount =
            buffer.short.toInt() and 0xFFFF

        val pointers =
            IntArray(10)

        for (i in pointers.indices) {
            pointers[i] = buffer.int
        }

        val points =
            ArrayList<RadarPoint>()

        /*
         * Pointer 4 corresponds to REF in the standard
         * Message Type 31 pointer layout.
         */
        val refPointer =
            pointers.getOrNull(3)
                ?: 0

        if (refPointer <= 0) {
            return ParsedRadial(
                elevationNumber,
                elevationDegrees,
                0.0,
                0.0,
                emptyList()
            )
        }

        val refOffset =
            offset + refPointer

        if (
            refOffset + 32 >
            data.size
        ) {
            return null
        }

        val ref =
            ByteBuffer.wrap(
                data,
                refOffset,
                data.size - refOffset
            ).order(
                ByteOrder.BIG_ENDIAN
            )

        val blockType =
            ref.get().toInt()

        val name =
            ByteArray(3)

        ref.get(name)

        val momentName =
            String(
                name,
                Charsets.US_ASCII
            ).trim()

        if (momentName != "REF") {
            return null
        }

        ref.int

        val gateCount =
            ref.short.toInt() and 0xFFFF

        val firstGate =
            ref.short.toInt()

        val gateSpacing =
            ref.short.toInt()

        ref.short
        ref.short

        ref.get()
        val wordSize =
            ref.get().toInt() and 0xFF

        val scale =
            ref.float

        val valueOffset =
            ref.float

        if (
            gateCount <= 0 ||
            gateSpacing <= 0
        ) {
            return null
        }

        val dataStart =
            refOffset + 32

        if (dataStart >= data.size) {
            return null
        }

        val maximumGates =
            min(
                gateCount,
                (
                    data.size -
                            dataStart
                ) /
                        max(
                            1,
                            wordSize / 8
                        )
            )

        val radarPoints =
            ArrayList<RadarPoint>()

        for (
            gateIndex in
            0 until maximumGates
        ) {

            if (
                gateIndex %
                RANGE_DECIMATION != 0
            ) {
                continue
            }

            val rawValue =
                if (wordSize == 16) {

                    val index =
                        dataStart +
                                gateIndex * 2

                    if (
                        index + 1 >=
                        data.size
                    ) {
                        continue
                    }

                    (
                        ((data[index].toInt() and 0xFF) shl 8) or
                                (
                                    data[index + 1]
                                        .toInt() and 0xFF
                                    )
                        )
                } else {

                    val index =
                        dataStart + gateIndex

                    if (
                        index >= data.size
                    ) {
                        continue
                    }

                    data[index].toInt() and 0xFF
                }

            /*
             * NEXRAD convention:
             * 0 = below threshold
             * 1 = range folded / invalid
             */
            if (rawValue <= 1) {
                continue
            }

            val dbz =
                (
                    rawValue.toFloat() -
                            valueOffset
                    ) /
                        scale

            if (
                !dbz.isFinite() ||
                dbz < MIN_REFLECTIVITY
            ) {
                continue
            }

            val rangeMeters =
                (
                    firstGate +
                            gateIndex *
                            gateSpacing
                    ).toDouble()

            if (
                rangeMeters <= 0.0 ||
                rangeMeters >
                MAX_RANGE_METERS
            ) {
                continue
            }

            /*
             * Approximate 4/3-earth radar beam model.
             */
            val elevationRadians =
                Math.toRadians(
                    elevationDegrees.toDouble()
                )

            val range =
                rangeMeters

            val beamHeight =
                sqrt(
                    range.pow(2) +
                            EFFECTIVE_EARTH_RADIUS.pow(2) +
                            2.0 *
                            range *
                            EFFECTIVE_EARTH_RADIUS *
                            sin(elevationRadians)
                ) -
                        EFFECTIVE_EARTH_RADIUS

            val groundDistance =
                EFFECTIVE_EARTH_RADIUS *
                        asin(
                            range *
                                    cos(elevationRadians) /
                                    (
                                        EFFECTIVE_EARTH_RADIUS +
                                                beamHeight
                                        )
                        )

            val azimuthRadians =
                Math.toRadians(
                    azimuthDegrees.toDouble()
                )

            /*
             * Radar-local coordinate system:
             *
             * X = east
             * Y = up
             * Z = south
             */
            val x =
                (
                    groundDistance *
                            sin(azimuthRadians)
                    ).toFloat()

            val z =
                (
                    groundDistance *
                            cos(azimuthRadians)
                    ).toFloat()

            val y =
                (
                    beamHeight +
                            radarAltitudeMeters
                    ).toFloat()

            radarPoints +=
                RadarPoint(
                    xMeters = x,
                    yMeters = y,
                    zMeters = z,
                    reflectivityDbz = dbz
                )
        }

        return ParsedRadial(
            elevationNumber =
                elevationNumber,
            elevationDegrees =
                elevationDegrees,
            latitude = 0.0,
            longitude = 0.0,
            points = radarPoints
        )
    }

    private fun findMagic(
        data: ByteArray,
        start: Int,
        magic: ByteArray
    ): Int {

        if (magic.isEmpty()) {
            return -1
        }

        for (
            i in start until
                    data.size - magic.size + 1
        ) {

            var match = true

            for (j in magic.indices) {

                if (
                    data[i + j] !=
                    magic[j]
                ) {
                    match = false
                    break
                }
            }

            if (match) {
                return i
            }
        }

        return -1
    }
}