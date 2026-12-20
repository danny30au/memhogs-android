package dev.collinsthomas.memhogs.ui

import dev.collinsthomas.memhogs.mem.Bytes
import dev.collinsthomas.memhogs.mem.Kibibytes
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {

    @Test
    fun formatsZeroAndNegativeAsZeroBytes() {
        assertEquals("0 B", humanReadableKb(Kibibytes.ZERO))
        assertEquals("0 B", humanReadableKb(Kibibytes(-128L)))
    }

    @Test
    fun formatsBinaryUnitsAcrossThresholds() {
        assertEquals("1.0 KiB", humanReadableKb(Kibibytes(1L)))
        assertEquals("512.0 KiB", humanReadableKb(Kibibytes(512L)))
        assertEquals("1.0 MiB", humanReadableKb(Kibibytes(1024L)))
        assertEquals("1.5 MiB", humanReadableKb(Kibibytes(1536L)))
        assertEquals("1.0 GiB", humanReadableKb(Kibibytes(1024L * 1024L)))
        assertEquals("1.0 TiB", humanReadableKb(Kibibytes(1024L * 1024L * 1024L)))
    }

    @Test
    fun promotesUnitWhenTenthsRoundingHitsBoundary() {
        assertEquals("1.0 GiB", humanReadableKb(Kibibytes(1024L * 1024L - 1L)))
        assertEquals("1.0 MiB", humanReadableKb(Kibibytes(1024L)))
    }

    @Test
    fun formatsMaxLongWithoutOverflow() {
        assertEquals("8192.0 EiB", humanReadableKb(Kibibytes(Long.MAX_VALUE)))
    }

    @Test
    fun formatsPercentages() {
        assertEquals("0.0%", percent(-0.5))
        assertEquals("0.0%", percent(0.0))
        assertEquals("15.3%", percent(0.1534))
        assertEquals("100.0%", percent(1.0))
    }

    @Test
    fun valueClassConversionsAndFractionsHandleZeroTotals() {
        assertEquals(Kibibytes(2L), Bytes(2048L).toKibibytes())
        assertEquals(0.0, Kibibytes(100L).fractionOf(Kibibytes.ZERO), 0.0)
        assertEquals(0.25, Kibibytes(25L).fractionOf(Kibibytes(100L)), 1e-9)
        assertEquals(0f, Bytes(100L).fractionOf(Bytes.ZERO), 0f)
        assertEquals(0.5f, Bytes(512L).fractionOf(Bytes(1024L)), 1e-6f)
    }
}
