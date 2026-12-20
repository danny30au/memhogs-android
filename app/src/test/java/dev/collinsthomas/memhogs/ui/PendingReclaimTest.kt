package dev.collinsthomas.memhogs.ui

import dev.collinsthomas.memhogs.mem.Kibibytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PendingReclaimTest {

    @Test
    fun ofReturnsNullWhenSelectionIsEmptyOrIneligible() {
        val snapshot = snapshotOf(
            group("com.example.a", "App A", 50_000L, canReclaim = false),
        )
        assertNull(PendingReclaim.of(snapshot, emptySet()) { it.canReclaim })
        assertNull(PendingReclaim.of(snapshot, setOf("com.example.a")) { it.canReclaim })
        assertNull(PendingReclaim.of(snapshot, setOf("com.example.missing")) { it.canReclaim })
    }

    @Test
    fun singleTargetComputesReclaimedAndDisappearedGroup() {
        val before = snapshotOf(
            group("com.example.a", "App A", 120_000L),
            group("com.example.b", "App B", 80_000L),
        )
        val pending = PendingReclaim.of(before, setOf("com.example.a")) { it.canReclaim }
        assertNotNull(pending)
        assertEquals(listOf("com.example.a"), pending!!.packageNames)

        val partialAfter = snapshotOf(
            group("com.example.a", "App A", 40_000L),
            group("com.example.b", "App B", 80_000L),
        )
        assertEquals(
            ReclaimResult.Reclaimed(listOf("App A"), Kibibytes(80_000L)),
            pending.resultAgainst(partialAfter),
        )

        val goneAfter = snapshotOf(group("com.example.b", "App B", 80_000L))
        assertEquals(
            ReclaimResult.Reclaimed(listOf("App A"), Kibibytes(120_000L)),
            pending.resultAgainst(goneAfter),
        )

        val grewAfter = snapshotOf(group("com.example.a", "App A", 130_000L))
        assertEquals(
            ReclaimResult.NothingToReclaim(listOf("App A")),
            pending.resultAgainst(grewAfter),
        )
    }

    @Test
    fun multiTargetSumsDeltaAcrossEligibleTargetsOnly() {
        val before = snapshotOf(
            group("com.example.a", "App A", 100_000L),
            group("com.example.b", "App B", 60_000L),
            group("com.example.sys", "System", 90_000L, canForceStop = false),
        )
        val pending = PendingReclaim.of(
            before,
            setOf("com.example.a", "com.example.b", "com.example.sys"),
        ) { it.canForceStop }!!

        assertEquals(listOf("com.example.a", "com.example.b"), pending.packageNames)

        val after = snapshotOf(
            group("com.example.a", "App A", 70_000L),
            group("com.example.sys", "System", 90_000L, canForceStop = false),
        )
        assertEquals(
            ReclaimResult.Reclaimed(listOf("App A", "App B"), Kibibytes(90_000L)),
            pending.resultAgainst(after),
        )

        val unchangedAfter = snapshotOf(
            group("com.example.a", "App A", 110_000L),
            group("com.example.b", "App B", 55_000L),
        )
        assertEquals(
            ReclaimResult.NothingToReclaim(listOf("App A", "App B")),
            pending.resultAgainst(unchangedAfter),
        )
    }

    private fun snapshotOf(vararg groups: UiGroup): UiSnapshot = UiSnapshot(
        total = Kibibytes(4_000_000L),
        used = Kibibytes(2_000_000L),
        totalText = "3.8 GiB",
        usedFraction = 0.5f,
        processCount = groups.size,
        groups = groups.toList(),
    )

    private fun group(
        key: String,
        label: String,
        memKb: Long,
        canReclaim: Boolean = true,
        canForceStop: Boolean = canReclaim,
    ): UiGroup = UiGroup(
        key = key,
        label = label,
        isApp = canReclaim,
        memText = humanReadableKb(Kibibytes(memKb)),
        mem = Kibibytes(memKb),
        shareOfRam = memKb / 4_000_000.0,
        shareText = percent(memKb / 4_000_000.0),
        canReclaim = canReclaim,
        canForceStop = canForceStop,
        members = emptyList(),
    )
}
