package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarPoint
import com.keiranhaas.threedradarcamera.model.RadarTilt
import com.keiranhaas.threedradarcamera.model.RadarVolume
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import kotlin.math.abs

class NexradLevel2Parser {

    private companion object {

        const val VOLUME_HEADER_SIZE = 24
        const val COMPRESSION_RECORD_SIZE = 12

        const val CTM_HEADER_SIZE = 12
        const val MESSAGE_HEADER_SIZE = 16

        const val LEGACY_RECORD_SIZE = 2432

        const val MESSAGE_TYPE_31 = 31

        const val MESSAGE_31_HEADER_SIZE = 72

        const val DATA_BLOCK_HEADER_SIZE = 24

        const val MINIMUM_REFLECTIVITY = 5f

        const val MAX_RENDER_RANGE_METERS = 230_000f
    }

    fun parse(data: ByteArray): RadarVolume {

        require(data.size >=
            VOLUME_HEADER_SIZE + COMPRESSION_RECORD_SIZE
        ) {
            "NEXRAD file is too small"
        }

        val volumeHeader =
            parseVolumeHeader(data)

        val recordData =
            decodeRecordPayload(data)

        val volumeState =
            VolumeState(
                radarId = volumeHeader.radarId,
                radarLatitude = 0.0,
                radarLongitude = 0.0,
                radarAltitudeMeters = 0.0,
                generatedAtMillis = volumeHeader.generatedAtMillis
            )

        var offset = 0

        while (
            offset +
            CTM_HEADER_SIZE +
            MESSAGE_HEADER_SIZE <=
            recordData.size
        ) {

            val recordStart = offset

            /*
             * Archive II records begin with a 12-byte CTM
             * header.
             */
            offset += CTM_HEADER_SIZE

            val messageSizeHalfwords =
                readUnsignedShort(
                    recordData,
                    offset
                )

            val messageType =
                recordData[offset + 3].toInt() and 0xFF

            /*
             * Determine the record length.
             *
             * Message 31 uses its message header size.
             * Legacy records use the 2432-byte Archive II
             * record size.
             */
            val recordLength =
                when {
                    messageSizeHalfwords == 0 ->
                        LEGACY_RECORD_SIZE

                    messageSizeHalfwords == 0xFFFF ->
                        readExtendedMessageLength(
                            recordData,
                            offset
                        )

                    messageType == 29 ||
                    messageType == MESSAGE_TYPE_31 ->
                        CTM_HEADER_SIZE +
                            messageSizeHalfwords * 2

                    else ->
                        LEGACY_RECORD_SIZE
                }

            if (
                recordLength <= 0 ||
                recordStart + recordLength >
                recordData.size
            ) {
                break
            }

            if (messageType == MESSAGE_TYPE_31) {
                parseMessage31(
                    recordData = recordData,
                    messageHeaderOffset = offset,
                    recordStart = recordStart,
                    recordLength = recordLength,
                    state = volumeState
                )
            }

            offset =
                recordStart + recordLength
        }

        require(volumeState.radarLatitude != 0.0 ||
                volumeState.radarLongitude != 0.0) {
            "No NEXRAD VOL block was found"
        }

        val tilts =
            volumeState.tilts
                .map { (elevationNumber, state) ->
                    RadarTilt(
                        elevationNumber = elevationNumber,
                        elevationDegrees = state.elevationDegrees,
                        points = state.points
                    )
                }
                .sortedBy { it.elevationNumber }

        return RadarVolume(
            radarId = volumeState.radarId,
            radarLatitude = volumeState.radarLatitude,
            radarLongitude = volumeState.radarLongitude,
            radarAltitudeMeters = volumeState.radarAltitudeMeters,
            generatedAtMillis = volumeState.generatedAtMillis,
            tilts = tilts
        )
    }

    private fun parseVolumeHeader(
        data: ByteArray
    ): VolumeHeader {

        val radarId =
            String(
                data,
                16,
                4,
                Charsets.US_ASCII
            ).trim()

        val modifiedJulianDate =
            readUnsignedInt(data, 12)

        val timeMilliseconds =
            readUnsignedInt(data, 16)

        /*
         * NEXRAD's modified Julian date uses:
         *
         * 1 = January 1, 1970
         */
        val generatedAtMillis =
            (
                (modifiedJulianDate - 1L) *
                    86_400_000L
                ) +
                timeMilliseconds

        return VolumeHeader(
            radarId = radarId,
            generatedAtMillis = generatedAtMillis
        )
    }

    private fun decodeRecordPayload(
        data: ByteArray
    ): ByteArray {

        val compressionRecordOffset =
            VOLUME_HEADER_SIZE

        val compressionSignature =
            String(
                data,
                compressionRecordOffset + 4,
                2,
                Charsets.US_ASCII
            )

        /*
         * BZ indicates the compressed Archive II format.
         *
         * Otherwise the remainder of the file contains
         * uncompressed Archive II records.
         */
        return if (compressionSignature == "BZ") {
            decompressBzipRecords(
                data,
                compressionRecordOffset
            )
        } else {
            data.copyOfRange(
                VOLUME_HEADER_SIZE +
                    COMPRESSION_RECORD_SIZE,
                data.size
            )
        }
    }

    private fun decompressBzipRecords(
        data: ByteArray,
        compressionRecordOffset: Int
    ): ByteArray {

        /*
         * The NEXRAD compressed format contains a control
         * word followed by BZip2 data. Additional BZip2
         * streams may follow in the same file.
         *
         * We use Commons Compress here rather than assuming
         * the entire file is one conventional .bz2 archive.
         */
        var cursor =
            compressionRecordOffset + 4

        val output =
            ByteArrayOutputStream()

        while (cursor + 3 < data.size) {

            if (
                data[cursor].toInt() != 'B'.code ||
                data[cursor + 1].toInt() != 'Z'.code ||
                data[cursor + 2].toInt() != 'h'.code
            ) {
                break
            }

            val compressedInput =
                ByteArrayInputStream(
                    data,
                    cursor,
                    data.size - cursor
                )

            val bz2 =
                BZip2CompressorInputStream(
                    compressedInput,
                    false
                )

            bz2.use { stream ->

                val buffer =
                    ByteArray(64 * 1024)

                while (true) {
                    val count =
                        stream.read(buffer)

                    if (count <= 0) {
                        break
                    }

                    output.write(
                        buffer,
                        0,
                        count
                    )
                }

                val compressedCount =
                    stream.compressedCount

                if (compressedCount <= 0) {
                    break
                }

                cursor +=
                    compressedCount.toInt()
            }

            /*
             * Each additional compressed block is preceded
             * by a four-byte control word.
             */
            cursor += 4
        }

        if (output.size() == 0) {
            throw IOException(
                "NEXRAD BZip2 payload could not be decoded"
            )
        }

        return output.toByteArray()
    }

    private fun parseMessage31(
        recordData: ByteArray,
        messageHeaderOffset: Int,
        recordStart: Int,
        recordLength: Int,
        state: VolumeState
    ) {

        val messageDataOffset =
            messageHeaderOffset +
                MESSAGE_HEADER_SIZE

        val messageDataLength =
            recordLength -
                CTM_HEADER_SIZE -
                MESSAGE_HEADER_SIZE

        if (
            messageDataLength <
            MESSAGE_31_HEADER_SIZE
        ) {
            return
        }

        if (
            messageDataOffset +
            MESSAGE_31_HEADER_SIZE >
            recordData.size
        ) {
            return
        }

        val message =
            recordData.copyOfRange(
                messageDataOffset,
                (
                    messageDataOffset +
                        messageDataLength
                ).coerceAtMost(recordData.size)
            )

        val stationId =
            readAscii(
                message,
                0,
                4
            )

        val azimuthDegrees =
            readFloat(message, 12)

        val compression =
            message[16].toInt() and 0xFF

        val elevationNumber =
            message[22].toInt() and 0xFF

        val elevationDegrees =
            readFloat(message, 24)

        val blockCount =
            readUnsignedShort(message, 30)

        /*
         * Message 31 Build 18/current format carries ten
         * four-byte block pointers beginning at byte 32.
         *
         * We intentionally read all ten rather than assuming
         * REF is always at a fixed pointer.
         */
        val pointerCount = 10

        val availablePointers =
            minOf(
                pointerCount,
                (message.size - 32) / 4
            )

        if (compression != 0) {
            /*
             * We don't silently decode a compressed Message 31
             * using the uncompressed block layout.
             */
            return
        }

        var reflectivityBlock:
            DataBlock? = null

        var volumeBlock:
            VolumeBlock? = null

        for (index in 0 until availablePointers) {

            val pointer =
                readUnsignedInt(
                    message,
                    32 + index * 4
                ).toInt()

            if (
                pointer <= 0 ||
                pointer >= message.size
            ) {
                continue
            }

            val blockName =
                readAscii(
                    message,
                    pointer + 1,
                    3
                )

            when (blockName) {

                "VOL" -> {
                    volumeBlock =
                        parseVolumeBlock(
                            message,
                            pointer
                        )
                }

                "REF" -> {
                    reflectivityBlock =
                        parseDataBlock(
                            message,
                            pointer
                        )
                }
            }
        }

        /*
         * The volume constants can appear in any pointer
         * position, so update radar metadata whenever one is
         * encountered.
         */
        volumeBlock?.let { volume ->

            state.radarLatitude =
                volume.latitude

            state.radarLongitude =
                volume.longitude

            state.radarAltitudeMeters =
                volume.siteAmslMeters.toDouble()
        }

        if (
            reflectivityBlock == null ||
            reflectivityBlock.numGates <= 0
        ) {
            return
        }

        val ref =
            reflectivityBlock

        val tiltState =
            state.tilts.getOrPut(
                elevationNumber
            ) {
                TiltState(
                    elevationDegrees =
                        elevationDegrees
                )
            }

        /*
         * NEXRAD REF values use:
         *
         * physical value =
         *      (raw - offset) / scale
         *
         * Raw 0 = missing
         * Raw 1 = range-folded
         *
         * This matches the established MetPy/Py-ART
         * implementations of Message 31.
         */
        for (gateIndex in 0 until ref.numGates) {

            val raw =
                ref.readGate(gateIndex)

            if (raw <= 1) {
                continue
            }

            val reflectivity =
                (
                    raw.toFloat() -
                        ref.offset
                    ) /
                    ref.scale

            if (
                !reflectivity.isFinite() ||
                reflectivity < MINIMUM_REFLECTIVITY ||
                reflectivity > 80f
            ) {
                continue
            }

            val rangeMeters =
                (
                    ref.firstGateKilometers +
                        gateIndex *
                        ref.gateWidthKilometers
                    ) *
                    1000.0

            if (
                rangeMeters >
                MAX_RENDER_RANGE_METERS
            ) {
                continue
            }

            val local =
                RadarGeometry.polarToLocal(
                    rangeMeters =
                        rangeMeters,
                    azimuthDegrees =
                        azimuthDegrees.toDouble(),
                    elevationDegrees =
                        elevationDegrees.toDouble(),
                    radarAntennaHeightMeters =
                        volumeBlock?.feedhornAglMeters
                            ?.toDouble()
                            ?: 0.0
                )

            tiltState.points +=
                RadarPoint(
                    eastMeters =
                        local.eastMeters,
                    upMeters =
                        local.upMeters,
                    northMeters =
                        local.northMeters,
                    reflectivityDbz =
                        reflectivity,
                    azimuthDegrees =
                        azimuthDegrees,
                    elevationDegrees =
                        elevationDegrees,
                    rangeMeters =
                        rangeMeters.toFloat()
                )
        }

        /*
         * stationId is normally identical to the volume header
         * station identifier. Keep this check here because it
         * makes malformed records easier to diagnose.
         */
        if (
            state.radarId.isBlank() &&
            stationId.isNotBlank()
        ) {
            state.radarId = stationId
        }

        /*
         * blockCount is useful when diagnosing unusual files.
         * We deliberately do not require an exact count because
         * the format allows optional blocks.
         */
        if (blockCount <= 0) {
            return
        }
    }

    private fun parseVolumeBlock(
        message: ByteArray,
        pointer: Int
    ): VolumeBlock? {

        if (
            pointer + 44 >
            message.size
        ) {
            return null
        }

        val latitude =
            readFloat(
                message,
                pointer + 8
            ).toDouble()

        val longitude =
            readFloat(
                message,
                pointer + 12
            ).toDouble()

        val siteAmslMeters =
            readShort(
                message,
                pointer + 16
            )

        val feedhornAglMeters =
            readUnsignedShort(
                message,
                pointer + 18
            )

        return VolumeBlock(
            latitude = latitude,
            longitude = longitude,
            siteAmslMeters = siteAmslMeters,
            feedhornAglMeters =
                feedhornAglMeters
        )
    }

    private fun parseDataBlock(
        message: ByteArray,
        pointer: Int
    ): DataBlock? {

        if (
            pointer +
            DATA_BLOCK_HEADER_SIZE >
            message.size
        ) {
            return null
        }

        val numGates =
            readUnsignedShort(
                message,
                pointer + 8
            )

        val firstGateKilometers =
            readUnsignedShort(
                message,
                pointer + 10
            ) / 1000.0

        val gateWidthKilometers =
            readUnsignedShort(
                message,
                pointer + 12
            ) / 1000.0

        val wordSize =
            message[pointer + 17].toInt() and 0xFF

        val scale =
            readFloat(
                message,
                pointer + 18
            )

        val offset =
            readFloat(
                message,
                pointer + 22
            )

        if (
            wordSize != 8 &&
            wordSize != 16
        ) {
            return null
        }

        val bytesPerGate =
            if (wordSize == 16) 2 else 1

        val dataOffset =
            pointer +
                DATA_BLOCK_HEADER_SIZE

        val dataEnd =
            dataOffset +
                numGates *
                bytesPerGate

        if (
            dataOffset < 0 ||
            dataEnd > message.size
        ) {
            return null
        }

        return DataBlock(
            data = message,
            dataOffset = dataOffset,
            numGates = numGates,
            firstGateKilometers =
                firstGateKilometers,
            gateWidthKilometers =
                gateWidthKilometers,
            wordSize = wordSize,
            scale = scale,
            offset = offset
        )
    }

    private fun readExtendedMessageLength(
        data: ByteArray,
        offset: Int
    ): Int {

        val high =
            readUnsignedShort(
                data,
                offset + 12
            )

        val low =
            readUnsignedShort(
                data,
                offset + 14
            )

        return (
            (high shl 16) or low
            ) +
            CTM_HEADER_SIZE
    }

    private fun readUnsignedShort(
        data: ByteArray,
        offset: Int
    ): Int {

        return ByteBuffer
            .wrap(data, offset, 2)
            .order(ByteOrder.BIG_ENDIAN)
            .short
            .toInt() and 0xFFFF
    }

    private fun readShort(
        data: ByteArray,
        offset: Int
    ): Int {

        return ByteBuffer
            .wrap(data, offset, 2)
            .order(ByteOrder.BIG_ENDIAN)
            .short
            .toInt()
    }

    private fun readUnsignedInt(
        data: ByteArray,
        offset: Int
    ): Long {

        return ByteBuffer
            .wrap(data, offset, 4)
            .order(ByteOrder.BIG_ENDIAN)
            .int
            .toLong() and 0xFFFFFFFFL
    }

    private fun readFloat(
        data: ByteArray,
        offset: Int
    ): Float {

        return ByteBuffer
            .wrap(data, offset, 4)
            .order(ByteOrder.BIG_ENDIAN)
            .float
    }

    private fun readAscii(
        data: ByteArray,
        offset: Int,
        length: Int
    ): String {

        if (
            offset < 0 ||
            offset + length >
            data.size
        ) {
            return ""
        }

        return String(
            data,
            offset,
            length,
            Charsets.US_ASCII
        ).trim()
    }

    private data class VolumeHeader(
        val radarId: String,
        val generatedAtMillis: Long
    )

    private class VolumeState(
        var radarId: String,
        var radarLatitude: Double,
        var radarLongitude: Double,
        var radarAltitudeMeters: Double,
        val generatedAtMillis: Long
    ) {
        val tilts =
            linkedMapOf<Int, TiltState>()
    }

    private class TiltState(
        val elevationDegrees: Float
    ) {
        val points =
            ArrayList<RadarPoint>()
    }

    private data class VolumeBlock(
        val latitude: Double,
        val longitude: Double,
        val siteAmslMeters: Int,
        val feedhornAglMeters: Int
    )

    private class DataBlock(
        private val data: ByteArray,
        private val dataOffset: Int,

        val numGates: Int,

        val firstGateKilometers: Double,
        val gateWidthKilometers: Double,

        val wordSize: Int,
        val scale: Float,
        val offset: Float
    ) {

        fun readGate(
            index: Int
        ): Int {

            return if (wordSize == 16) {

                ByteBuffer
                    .wrap(
                        data,
                        dataOffset + index * 2,
                        2
                    )
                    .order(ByteOrder.BIG_ENDIAN)
                    .short
                    .toInt() and 0xFFFF

            } else {

                data[
                    dataOffset + index
                ].toInt() and 0xFF
            }
        }
    }
}