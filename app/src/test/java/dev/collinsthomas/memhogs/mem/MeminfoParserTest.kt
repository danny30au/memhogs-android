package dev.collinsthomas.memhogs.mem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeminfoParserTest {

    @Test
    fun emptyInputReturnsEmptySnapshot() {
        val snapshot = MeminfoParser.parse("")
        assertEquals(Kibibytes.ZERO, snapshot.totalRam)
        assertEquals(Kibibytes.ZERO, snapshot.freeRam)
        assertEquals(Kibibytes.ZERO, snapshot.usedRam)
        assertTrue(snapshot.processes.isEmpty())
    }

    @Test
    fun parsesAndroid15MeminfoFixtureWithKUnit() {
        val android15Fixture = """
            Applications Memory Usage (in Kilobytes):
            Uptime: 14239011 Realtime: 28901234

            Total PSS by process:
                412,345K: com.android.chrome (pid 1842 / activities)
                215,100K: system (pid 1012)
                 98,420K: com.android.chrome:sandboxed_process0:org.chromium.content.Sandboxed0:0 (pid 4901)
                 12,340K: surfaceflinger (pid 742)

            Total PSS by OOM adjustment:
                215,100K: Native
                     12,340K: surfaceflinger (pid 742)

            Total PSS by category:
                300,000K: Native

            Total RAM: 11,842,560K (status normal)
             Free RAM:  4,120,000K (  812,000K cached pss + 2,500,000K cached kernel +   808,000K free)
             Used RAM:  7,102,400K (6,200,000K used pss +   902,400K kernel)
             Lost RAM:    620,160K
        """.trimIndent()

        val snapshot = MeminfoParser.parse(android15Fixture)

        assertEquals(Kibibytes(11_842_560L), snapshot.totalRam)
        assertEquals(Kibibytes(4_120_000L), snapshot.freeRam)
        assertEquals(Kibibytes(7_102_400L), snapshot.usedRam)
        assertEquals(4, snapshot.processes.size)
        assertEquals(
            MeminfoParser.ProcessSample("com.android.chrome", 1842, Kibibytes(412_345L)),
            snapshot.processes[0],
        )
        assertEquals(
            MeminfoParser.ProcessSample("system", 1012, Kibibytes(215_100L)),
            snapshot.processes[1],
        )
        assertEquals(
            MeminfoParser.ProcessSample(
                "com.android.chrome:sandboxed_process0:org.chromium.content.Sandboxed0:0",
                4901,
                Kibibytes(98_420L),
            ),
            snapshot.processes[2],
        )
        assertEquals(
            MeminfoParser.ProcessSample("surfaceflinger", 742, Kibibytes(12_340L)),
            snapshot.processes[3],
        )
    }

    @Test
    fun parsesAndroid8LegacyKbUnitFormat() {
        val android8Fixture = """
            Total PSS by process:
                180,224 kB: com.android.systemui (pid 2210)
                 45,000 kB: com.example.app (pid 3311 / activities)

            Total RAM: 3,840,000 kB (status normal)
             Free RAM: 1,200,000 kB
             Used RAM: 2,400,000 kB
        """.trimIndent()

        val snapshot = MeminfoParser.parse(android8Fixture)

        assertEquals(Kibibytes(3_840_000L), snapshot.totalRam)
        assertEquals(Kibibytes(1_200_000L), snapshot.freeRam)
        assertEquals(Kibibytes(2_400_000L), snapshot.usedRam)
        assertEquals(
            listOf(
                MeminfoParser.ProcessSample("com.android.systemui", 2210, Kibibytes(180_224L)),
                MeminfoParser.ProcessSample("com.example.app", 3311, Kibibytes(45_000L)),
            ),
            snapshot.processes,
        )
    }

    @Test
    fun sortsUnsortedProcessesDescendingByPss() {
        val fixture = """
            Total PSS by process:
                 10,000K: com.example.small (pid 10)
                120,000K: com.example.large (pid 20)
                 50,000K: com.example.mid (pid 30)
            Total PSS by OOM adjustment:
                 99,999K: ignored.section (pid 99)
            Total RAM: 4,000,000K
             Free RAM: 1,000,000K
             Used RAM: 3,000,000K
        """.trimIndent()

        val snapshot = MeminfoParser.parse(fixture)

        assertEquals(
            listOf("com.example.large", "com.example.mid", "com.example.small"),
            snapshot.processes.map { it.name },
        )
    }

    @Test
    fun ignoresMalformedAndOverflowLines() {
        val fixture = """
            Total PSS by process:
                 50,000K: com.example.valid (pid 42)
                 50,000K: com.example.badpid (pid 42foo)
                 50,000K: com.example.hugepid (pid 999999999999999)
            99999999999999999999999K: com.example.hugepss (pid 43)
                 50,000K: com.example.extra (pid 44) trailing
                 50,000M: com.example.wrongunit (pid 45)

            Total RAM: 1,000,000K
        """.trimIndent()

        val snapshot = MeminfoParser.parse(fixture)

        assertEquals(
            listOf(MeminfoParser.ProcessSample("com.example.valid", 42, Kibibytes(50_000L))),
            snapshot.processes,
        )
        assertEquals(Kibibytes(1_000_000L), snapshot.totalRam)
    }
}
