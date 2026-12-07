package com.keiranhaas.threedradarcamera.radar

import com.keiranhaas.threedradarcamera.model.RadarSweep
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * One rendered elevation scan and the vertical slice of space it represents.
 *
 * NEXRAD split cuts and SAILS re-scans repeat an elevation angle. Only one
 * sweep per angle is rendered; [duplicateElevationNumbers] lists the others.
 */
class SweepLayer(
    val sweep: RadarSweep,
    val lowerElevationDegrees: Float,
    val upperElevationDegrees: Float,
    val duplicateElevationNumbers: List<Int>
) {
    val elevationNumber: Int
        get() = sweep.elevationNumber

    val elevationDegrees: Float
        get() = sweep.elevationDegrees
}

object SweepLayers {

    private const val DUPLICATE_TOLERANCE_DEGREES = 0.25f

    /**
     * Vertical extent of each layer is the beam (elevation ± beamwidth / 2),
     * trimmed at the midpoint to the neighbouring layer so adjacent beams
     * never overlap. Where scans are spaced wider than the beam, the
     * unsampled gap is left empty.
     */
    fun build(
        sweeps: List<RadarSweep>,
        beamwidthDegrees: Float = RadarGeometry.NEXRAD_BEAMWIDTH_DEGREES
    ): List<SweepLayer> {
        val sorted = sweeps
            .filter { it.radialCount > 0 && it.gateCount > 0 }
            .sortedBy { it.elevationDegrees }

        val groups = ArrayList<MutableList<RadarSweep>>()
        for (sweep in sorted) {
            val current = groups.lastOrNull()
            if (
                current != null &&
                abs(sweep.elevationDegrees - current.first().elevationDegrees) <=
                DUPLICATE_TOLERANCE_DEGREES
            ) {
                current += sweep
            } else {
                groups += mutableListOf(sweep)
            }
        }

        val chosen = groups.map { group ->
            val best = group.maxWith(
                compareBy<RadarSweep> { it.maximumRangeMeters }
                    .thenBy { it.validGateCount }
                    .thenBy { it.elevationNumber }
            )
            best to group.filter { it !== best }.map { it.elevationNumber }
        }

        val halfBeam = beamwidthDegrees / 2f

        return chosen.mapIndexed { index, (sweep, duplicates) ->
            val elevation = sweep.elevationDegrees
            val below = chosen.getOrNull(index - 1)?.first?.elevationDegrees
            val above = chosen.getOrNull(index + 1)?.first?.elevationDegrees

            val lower =
                if (below == null) elevation - halfBeam
                else max(elevation - halfBeam, (below + elevation) / 2f)

            val upper =
                if (above == null) elevation + halfBeam
                else min(elevation + halfBeam, (elevation + above) / 2f)

            SweepLayer(
                sweep = sweep,
                lowerElevationDegrees = lower,
                upperElevationDegrees = upper,
                duplicateElevationNumbers = duplicates
            )
        }
    }
}