package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarSweep
import com.keiranhaas.threedradarcamera.model.RadarVolume
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * NEXRAD Archive II (Level II) reflectivity decoder.
 *
 * Layout follows ROC ICD 2620002 (Message 31) and matches Py-ART / MetPy:
 * - 24-byte volume header: "AR2V00xx.nnn", date (uint32 @12), time ms (uint32 @16), ICAO @20.
 * - Then either LDM blocks (int32 control word + BZip2 stream) or raw records.
 * - Each record: 12-byte CTM header + 16-byte message header + body.
 *   Message 31 length = halfwords * 2 (+12 CTM); all other messages use 2432-byte frames.
 * - Generic data block header is 28 bytes; word size @19, scale @20, offset @24.
 */
class NexradLevel2Parser {

    private companion object {
        const val VOLUME_HEADER_SIZE = 24
        const val CTM_HEADER_SIZE = 12
        const val MESSAGE_HEADER_SIZE = 16
        const val LEGACY_RECORD_SIZE = 2432
        const val MESSAGE_TYPE_31 = 31
        const val MESSAGE_31_HEADER_SIZE = 32
        const val MAX_BLOCK_POINTERS = 10
        const val DATA_BLOCK_HEADER_SIZE = 28
        const val VOLUME_BLOCK_SIZE = 44
        const val RAW_MISSING = 0
        const val RAW_RANGE_FOLDED = 1
    }

    fun parse(data: ByteArray): RadarVolume {
        if (data.size < VOLUME_HEADER_SIZE + CTM_HEADER_SIZE) {
            throw IOException("NEXRAD file is too small (${data.size} bytes)")
        }

        val signature = String(data, 0, 4, Charsets.US_ASCII)
        if (signature != "AR2V" && signature != "ARCH") {
            throw IOException("Not an Archive II file (signature '$signature')")
        }

        val state = VolumeState(
            radarId = readAscii(data, 20, 4),
            generatedAtMillis =
                (readUInt32(data, 12) - 1L) * 86_400_000L + readUInt32(data, 16)
        )

        val reader = RecordReader(state)

        if (isBzipCompressed(data)) {
            decodeLdmBlocks(data, reader)
        } else {
            val marker = readUInt16(data, VOLUME_HEADER_SIZE + 4)
            if (marker != 0 && marker != LEGACY_RECORD_SIZE) {
                throw IOException(
                    "Unknown Archive II compression record (0x%04X)".format(marker)
                )
            }
            reader.feed(data, VOLUME_HEADER_SIZE, data.size)
        }
        reader.finish()

        if (!state.hasSiteLocation) {
            throw IOException("No Message 31 VOL block was found")
        }

        val sweeps = state.buildSweeps()
        if (sweeps.isEmpty()) {
            throw IOException("No reflectivity (REF) data was found")
        }

        return RadarVolume(
            radarId = state.radarId,
            radarLatitude = state.latitude,
            radarLongitude = state.longitude,
            radarAltitudeMeters = state.siteAmslMeters,
            feedhornHeightMeters = state.feedhornAglMeters,
            generatedAtMillis = state.generatedAtMillis,
            sweeps = sweeps,
            parserWarnings = state.warnings()
        )
    }

    private fun isBzipCompressed(data: ByteArray): Boolean {
        val start = VOLUME_HEADER_SIZE + 4
        return data.size > start + 2 &&
            data[start] == 'B'.code.toByte() &&
            data[start + 1] == 'Z'.code.toByte() &&
            data[start + 2] == 'h'.code.toByte()
    }

    private fun decodeLdmBlocks(data: ByteArray, reader: RecordReader) {
        var cursor = VOLUME_HEADER_SIZE
        var blocks = 0

        while (cursor + 4 <= data.size) {
            val length = abs(readInt32(data, cursor))
            if (length == 0) break

            val start = cursor + 4
            if (start + length > data.size) {
                reader.state.truncatedBlocks++
                break
            }

            val decompressed = BZip2CompressorInputStream(
                ByteArrayInputStream(data, start, length),
                true
            ).use { it.readAllBytes() }

            reader.feed(decompressed, 0, decompressed.size)
            cursor = start + length
            blocks++
        }

        if (blocks == 0) {
            throw IOException("NEXRAD BZip2 payload could not be decoded")
        }
    }

    private inner class RecordReader(val state: VolumeState) {

        private var pending = ByteArray(0)

        fun feed(source: ByteArray, from: Int, to: Int) {
            val buffer: ByteArray
            var offset: Int
            val end: Int
            if (pending.isEmpty()) {
                buffer = source
                offset = from
                end = to
            } else {
                buffer = pending + source.copyOfRange(from, to)
                offset = 0
                end = buffer.size
            }

            while (offset + CTM_HEADER_SIZE + MESSAGE_HEADER_SIZE <= end) {
                val header = offset + CTM_HEADER_SIZE
                val halfwords = readUInt16(buffer, header)
                val type = buffer[header + 3].toInt() and 0xFF

                val length =
                    if (type == MESSAGE_TYPE_31 && halfwords * 2 >= MESSAGE_HEADER_SIZE) {
                        CTM_HEADER_SIZE + halfwords * 2
                    } else {
                        LEGACY_RECORD_SIZE
                    }

                if (offset + length > end) break

                if (type == MESSAGE_TYPE_31) {
                    parseMessage31(
                        buffer,
                        header + MESSAGE_HEADER_SIZE,
                        offset + length,
                        state
                    )
                }
                offset += length
            }

            pending = if (offset < end) buffer.copyOfRange(offset, end) else ByteArray(0)
        }

        fun finish() {
            if (pending.size >= CTM_HEADER_SIZE + MESSAGE_HEADER_SIZE) {
                state.truncatedBlocks++
            }
            pending = ByteArray(0)
        }
    }

    private fun parseMessage31(
        buffer: ByteArray,
        start: Int,
        end: Int,
        state: VolumeState
    ) {
        if (start + MESSAGE_31_HEADER_SIZE > end) return
        state.message31Count++

        val azimuth = readFloat(buffer, start + 12)
        val compression = buffer[start + 16].toInt() and 0xFF
        val azimuthSpacingCode = buffer[start + 20].toInt() and 0xFF
        val elevationNumber = buffer[start + 22].toInt() and 0xFF
        val elevation = readFloat(buffer, start + 24)
        val blockCount = readUInt16(buffer, start + 30)

        if (compression != 0) {
            state.compressedRadialsSkipped++
            return
        }

        val pointerCount = minOf(blockCount, MAX_BLOCK_POINTERS)
        var reflectivity: ReflectivityBlock? = null

        for (index in 0 until pointerCount) {
            val pointerOffset = start + MESSAGE_31_HEADER_SIZE + index * 4
            if (pointerOffset + 4 > end) break

            val pointer = readUInt32(buffer, pointerOffset)
            if (pointer <= 0L) continue

            val block = start + pointer.toInt()
            if (block < start || block + 4 > end) continue

            when (readAscii(buffer, block + 1, 3)) {
                "VOL" -> if (block + VOLUME_BLOCK_SIZE <= end) {
                    state.latitude = readFloat(buffer, block + 8).toDouble()
                    state.longitude = readFloat(buffer, block + 12).toDouble()
                    state.siteAmslMeters = readInt16(buffer, block + 16).toDouble()
                    state.feedhornAglMeters = readUInt16(buffer, block + 18).toDouble()
                    state.hasSiteLocation = true
                }

                "REF" -> reflectivity = readReflectivityBlock(buffer, block, end, state)
            }
        }

        val ref = reflectivity ?: return
        if (!azimuth.isFinite() || !elevation.isFinite()) {
            state.invalidRadialsSkipped++
            return
        }

        val azimuthSpacing = when (azimuthSpacingCode) {
            1 -> 0.5f
            2 -> 1.0f
            else -> 0f
        }

        state.sweep(elevationNumber).add(
            RadialRecord(
                azimuthDegrees = ((azimuth % 360f) + 360f) % 360f,
                elevationDegrees = elevation,
                azimuthSpacingDegrees = azimuthSpacing,
                firstGateMeters = ref.firstGateMeters,
                gateSpacingMeters = ref.gateSpacingMeters,
                values = ref.values
            )
        )
    }

    private fun readReflectivityBlock(
        buffer: ByteArray,
        block: Int,
        end: Int,
        state: VolumeState
    ): ReflectivityBlock? {
        if (block + DATA_BLOCK_HEADER_SIZE > end) return null

        val gateCount = readUInt16(buffer, block + 8)
        val firstGateMeters = readUInt16(buffer, block + 10).toFloat()
        val gateSpacingMeters = readUInt16(buffer, block + 12).toFloat()
        val wordSize = buffer[block + 19].toInt() and 0xFF
        val scale = readFloat(buffer, block + 20)
        val offset = readFloat(buffer, block + 24)

        val bytesPerGate = when (wordSize) {
            8 -> 1
            16 -> 2
            else -> {
                state.invalidRadialsSkipped++
                return null
            }
        }

        if (
            gateCount == 0 ||
            gateSpacingMeters <= 0f ||
            scale == 0f ||
            !scale.isFinite() ||
            !offset.isFinite()
        ) {
            state.invalidRadialsSkipped++
            return null
        }

        val dataStart = block + DATA_BLOCK_HEADER_SIZE
        if (dataStart + gateCount * bytesPerGate > end) {
            state.invalidRadialsSkipped++
            return null
        }

        val values = ShortArray(gateCount)
        for (gate in 0 until gateCount) {
            val raw =
                if (bytesPerGate == 1) {
                    buffer[dataStart + gate].toInt() and 0xFF
                } else {
                    readUInt16(buffer, dataStart + gate * 2)
                }

            values[gate] =
                if (raw == RAW_MISSING || raw == RAW_RANGE_FOLDED) {
                    RadarSweep.NO_DATA
                } else {
                    val dbz = (raw - offset) / scale
                    if (dbz.isFinite() && dbz > -100f && dbz < 200f) {
                        (dbz * 10f).roundToInt().toShort()
                    } else {
                        RadarSweep.NO_DATA
                    }
                }
        }

        return ReflectivityBlock(firstGateMeters, gateSpacingMeters, values)
    }

    private class ReflectivityBlock(
        val firstGateMeters: Float,
        val gateSpacingMeters: Float,
        val values: ShortArray
    )

    private class RadialRecord(
        val azimuthDegrees: Float,
        val elevationDegrees: Float,
        val azimuthSpacingDegrees: Float,
        val firstGateMeters: Float,
        val gateSpacingMeters: Float,
        val values: ShortArray
    )

    private class VolumeState(
        var radarId: String,
        val generatedAtMillis: Long
    ) {
        var latitude = 0.0
        var longitude = 0.0
        var siteAmslMeters = 0.0
        var feedhornAglMeters = 0.0
        var hasSiteLocation = false

        var message31Count = 0
        var compressedRadialsSkipped = 0
        var invalidRadialsSkipped = 0
        var inconsistentRadialsSkipped = 0
        var truncatedBlocks = 0

        private val radials = linkedMapOf<Int, MutableList<RadialRecord>>()

        fun sweep(elevationNumber: Int): MutableList<RadialRecord> =
            radials.getOrPut(elevationNumber) { ArrayList(720) }

        fun buildSweeps(): List<RadarSweep> =
            radials.entries
                .sortedBy { it.key }
                .mapNotNull { (number, records) -> buildSweep(number, records) }

        private fun buildSweep(
            elevationNumber: Int,
            records: List<RadialRecord>
        ): RadarSweep? {
            if (records.isEmpty()) return null

            val reference = records
                .groupingBy { it.firstGateMeters to it.gateSpacingMeters }
                .eachCount()
                .maxBy { it.value }
                .key

            val usable = records.filter {
                it.firstGateMeters == reference.first &&
                    it.gateSpacingMeters == reference.second
            }
            inconsistentRadialsSkipped += records.size - usable.size

            val sorted = usable.sortedBy { it.azimuthDegrees }
            val gateCount = sorted.maxOf { it.values.size }

            val spacing = sorted
                .map { it.azimuthSpacingDegrees }
                .filter { it > 0f }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
                ?: (360f / sorted.size)

            val elevations = FloatArray(sorted.size) { sorted[it].elevationDegrees }
            val reflectivity = ShortArray(sorted.size * gateCount) { RadarSweep.NO_DATA }

            sorted.forEachIndexed { radial, record ->
                record.values.copyInto(reflectivity, radial * gateCount)
            }

            return RadarSweep(
                elevationNumber = elevationNumber,
                elevationDegrees = elevations.sortedArray()[elevations.size / 2],
                firstGateMeters = reference.first,
                gateSpacingMeters = reference.second,
                gateCount = gateCount,
                azimuthSpacingDegrees = spacing,
                azimuthDegrees = FloatArray(sorted.size) { sorted[it].azimuthDegrees },
                radialElevationDegrees = elevations,
                reflectivityTenths = reflectivity
            )
        }

        fun warnings(): List<String> = buildList {
            if (compressedRadialsSkipped > 0) {
                add("$compressedRadialsSkipped Message 31 radials used unsupported per-radial compression and were skipped")
            }
            if (invalidRadialsSkipped > 0) {
                add("$invalidRadialsSkipped radials had invalid REF block headers and were skipped")
            }
            if (inconsistentRadialsSkipped > 0) {
                add("$inconsistentRadialsSkipped radials had a gate layout different from their sweep and were skipped")
            }
            if (truncatedBlocks > 0) {
                add("File ended inside a record; the volume may be incomplete")
            }
        }
    }

    private fun readUInt16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun readInt16(data: ByteArray, offset: Int): Int =
        readUInt16(data, offset).toShort().toInt()

    private fun readInt32(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)

    private fun readUInt32(data: ByteArray, offset: Int): Long =
        readInt32(data, offset).toLong() and 0xFFFFFFFFL

    private fun readFloat(data: ByteArray, offset: Int): Float =
        Float.fromBits(readInt32(data, offset))

    private fun readAscii(data: ByteArray, offset: Int, length: Int): String {
        if (offset < 0 || offset + length > data.size) return ""
        return String(data, offset, length, Charsets.US_ASCII).trim { it <= ' ' }
    }
}