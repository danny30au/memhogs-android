package dev.collinsthomas.memhogs.ui

import kotlin.math.roundToLong

private const val KB_PER_MIB = 1024L
private const val KB_PER_GIB = 1024L * 1024L
private const val TENTHS_PER_MIB = 10.0 / 1024.0
private const val TENTHS_PER_GIB = 10.0 / (1024.0 * 1024.0)

fun humanReadableKb(kb: Long): String {
    if (kb <= 0L) return "0 B"
    if (kb < KB_PER_MIB) {
        return StringBuilder(12).append(kb).append(".0 KiB").toString()
    }
    if (kb < KB_PER_GIB) {
        return formatTenths((kb * TENTHS_PER_MIB).roundToLong(), " MiB")
    }
    return formatTenths((kb * TENTHS_PER_GIB).roundToLong(), " GiB")
}

internal fun formatSharePercent(share: Double): String {
    if (share <= 0.0) return "0.0%"
    return formatTenths((share * 1000.0).roundToLong(), "%")
}

private fun formatTenths(tenths: Long, suffix: String): String {
    val whole = tenths / 10L
    val frac = tenths % 10L
    return StringBuilder(12)
        .append(whole)
        .append('.')
        .append(frac)
        .append(suffix)
        .toString()
}
