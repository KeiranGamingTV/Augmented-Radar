package com.keiranhaas.threedradarcamera.radar

object ScanAge {

    const val STALE_MINUTES = 20L

    fun ageMinutes(nowMillis: Long, scanMillis: Long): Long =
        ((nowMillis - scanMillis).coerceAtLeast(0L)) / 60_000L

    fun isStale(nowMillis: Long, scanMillis: Long): Boolean =
        ageMinutes(nowMillis, scanMillis) >= STALE_MINUTES

    fun describe(nowMillis: Long, scanMillis: Long): String {
        val minutes = ageMinutes(nowMillis, scanMillis)
        return when {
            minutes < 1L -> "Scan just now"
            minutes < 60L -> "Scan $minutes min ago"
            else -> "Scan ${minutes / 60L} h ${minutes % 60L} min ago"
        }
    }
}