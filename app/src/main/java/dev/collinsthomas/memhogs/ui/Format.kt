package dev.collinsthomas.memhogs.ui

import dev.collinsthomas.memhogs.mem.Kibibytes
import kotlin.math.roundToLong

private const val KIB_PER_UNIT = 1024.0
private const val KIB_PER_UNIT_TENTHS = 10_240L
private const val BINARY_UNIT_PREFIXES = "KMGTPE"

fun humanReadableKb(kb: Kibibytes): String {
    val value = kb.value
    if (value <= 0L) return "0 B"
    var scaled = value.toDouble()
    var unitIndex = 0
    val maxIndex = BINARY_UNIT_PREFIXES.lastIndex
    while (scaled >= KIB_PER_UNIT && unitIndex < maxIndex) {
        scaled /= KIB_PER_UNIT
        unitIndex++
    }
    var tenths = (scaled * 10.0).roundToLong()
    if (tenths >= KIB_PER_UNIT_TENTHS && unitIndex < maxIndex) {
        tenths = ((scaled / KIB_PER_UNIT) * 10.0).roundToLong()
        unitIndex++
    }
    val whole = tenths / 10L
    val frac = tenths % 10L
    return StringBuilder(12)
        .append(whole)
        .append('.')
        .append(frac)
        .append(' ')
        .append(BINARY_UNIT_PREFIXES[unitIndex])
        .append("iB")
        .toString()
}

fun percent(fraction: Double): String {
    if (fraction <= 0.0) return "0.0%"
    val tenths = (fraction * 1000.0).roundToLong()
    val whole = tenths / 10L
    val frac = tenths % 10L
    return StringBuilder(8)
        .append(whole)
        .append('.')
        .append(frac)
        .append('%')
        .toString()
}
