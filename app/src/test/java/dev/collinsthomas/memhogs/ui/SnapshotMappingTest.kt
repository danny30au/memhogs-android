package dev.collinsthomas.memhogs.ui

import dev.collinsthomas.memhogs.mem.Kibibytes
import dev.collinsthomas.memhogs.mem.MeminfoParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotMappingTest {

    @Test
    fun mapsReclaimAndForceStopPermissionsByOwnerType() {
        val snapshot = MeminfoParser.Snapshot(
            totalRam = Kibibytes(1_000_000L),
            freeRam = Kibibytes(200_000L),
            usedRam = Kibibytes(800_000L),
            processes = listOf(
                MeminfoParser.ProcessSample("com.android.chrome", 10, Kibibytes(200_000L)),
                MeminfoParser.ProcessSample("com.android.chrome:gpu", 11, Kibibytes(50_000L)),
                MeminfoParser.ProcessSample("com.android.systemui", 20, Kibibytes(180_000L)),
                MeminfoParser.ProcessSample("dev.collinsthomas.memhogs", 30, Kibibytes(40_000L)),
                MeminfoParser.ProcessSample("surfaceflinger", 40, Kibibytes(30_000L)),
            ),
        )
        val labels = mapOf(
            "com.android.chrome" to "Chrome",
            "com.android.systemui" to "System UI",
            "dev.collinsthomas.memhogs" to "memhogs",
        )

        val ui = snapshot.toUiSnapshot(
            appLabelOf = { labels[it] },
            ownPackage = "dev.collinsthomas.memhogs",
            isPersistentApp = { it == "com.android.systemui" },
        )

        assertEquals(Kibibytes(1_000_000L), ui.total)
        assertEquals(Kibibytes(800_000L), ui.used)
        assertEquals(0.8f, ui.usedFraction, 1e-6f)
        assertEquals(5, ui.processCount)

        val byKey = ui.groups.associateBy { it.key }
        val chrome = byKey.getValue("com.android.chrome")
        assertTrue(chrome.canReclaim)
        assertTrue(chrome.canForceStop)
        assertEquals(listOf("com.android.chrome", "gpu"), chrome.members.map { it.name })
        assertEquals("25.0%", chrome.shareText)

        val systemUi = byKey.getValue("com.android.systemui")
        assertTrue(systemUi.canReclaim)
        assertFalse(systemUi.canForceStop)

        val self = byKey.getValue("dev.collinsthomas.memhogs")
        assertFalse(self.canReclaim)
        assertFalse(self.canForceStop)

        val daemon = byKey.getValue("surfaceflinger")
        assertFalse(daemon.isApp)
        assertFalse(daemon.canReclaim)
        assertFalse(daemon.canForceStop)
    }

    @Test
    fun clampsUsedFractionAndHandlesZeroTotalRam() {
        val overfull = MeminfoParser.Snapshot(
            totalRam = Kibibytes(100L),
            freeRam = Kibibytes.ZERO,
            usedRam = Kibibytes(150L),
            processes = emptyList(),
        ).toUiSnapshot(
            appLabelOf = { null },
            ownPackage = "dev.collinsthomas.memhogs",
            isPersistentApp = { false },
        )
        assertEquals(1f, overfull.usedFraction, 0f)

        val zeroTotal = MeminfoParser.Snapshot(
            totalRam = Kibibytes.ZERO,
            freeRam = Kibibytes.ZERO,
            usedRam = Kibibytes(50L),
            processes = emptyList(),
        ).toUiSnapshot(
            appLabelOf = { null },
            ownPackage = "dev.collinsthomas.memhogs",
            isPersistentApp = { false },
        )
        assertEquals(0f, zeroTotal.usedFraction, 0f)
        assertEquals("0 B", zeroTotal.totalText)
    }
}
