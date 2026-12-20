package dev.collinsthomas.memhogs.mem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupingTest {

    @Test
    fun emptyInputReturnsEmptyList() {
        assertTrue(groupByOwner(emptyList()) { null }.isEmpty())
    }

    @Test
    fun rollsHelperAndDottedPlayServicesIntoOwningApp() {
        val labels = mapOf(
            "com.android.chrome" to "Chrome",
            "com.google.android.gms" to "Google Play services",
        )
        val processes = listOf(
            MeminfoParser.ProcessSample("com.android.chrome", 100, Kibibytes(120_000L)),
            MeminfoParser.ProcessSample("com.android.chrome:privileged_process0", 101, Kibibytes(40_000L)),
            MeminfoParser.ProcessSample("com.android.chrome:sandboxed_process0", 102, Kibibytes(80_000L)),
            MeminfoParser.ProcessSample("com.google.android.gms.persistent", 200, Kibibytes(90_000L)),
            MeminfoParser.ProcessSample("com.google.android.gms", 201, Kibibytes(60_000L)),
        )

        val groups = groupByOwner(processes) { labels[it] }

        assertEquals(2, groups.size)
        val chrome = groups[0]
        assertEquals("com.android.chrome", chrome.owner)
        assertEquals("Chrome", chrome.label)
        assertTrue(chrome.isApp)
        assertEquals(Kibibytes(240_000L), chrome.pss)
        assertEquals(listOf(100, 102, 101), chrome.members.map { it.pid })

        val gms = groups[1]
        assertEquals("com.google.android.gms", gms.owner)
        assertEquals("Google Play services", gms.label)
        assertTrue(gms.isApp)
        assertEquals(Kibibytes(150_000L), gms.pss)
        assertEquals(listOf(200, 201), gms.members.map { it.pid })
    }

    @Test
    fun stopsBeforeSingleSegmentAndroidFrameworkPackage() {
        val labels = mapOf("android" to "Android System")
        val processes = listOf(
            MeminfoParser.ProcessSample("android.hardware.audio.service", 500, Kibibytes(25_000L)),
        )

        val groups = groupByOwner(processes) { labels[it] }

        assertEquals(1, groups.size)
        assertEquals("android.hardware.audio.service", groups[0].owner)
        assertFalse(groups[0].isApp)
    }

    @Test
    fun skipsAppLabelLookupForDotlessDaemons() {
        val queried = ArrayList<String>()
        val processes = listOf(
            MeminfoParser.ProcessSample("surfaceflinger", 742, Kibibytes(18_000L)),
            MeminfoParser.ProcessSample("zygote64", 611, Kibibytes(12_000L)),
        )

        val groups = groupByOwner(processes) { pkg ->
            queried.add(pkg)
            null
        }

        assertTrue(queried.isEmpty())
        assertEquals(listOf("surfaceflinger", "zygote64"), groups.map { it.owner })
        assertTrue(groups.none { it.isApp })
    }

    @Test
    fun attributesIsolatedProcessToHostPackageBeforeNameLookup() {
        val labels = mapOf(
            "com.example.reader" to "Reader",
            "com.google.android.webview" to "Android System WebView",
        )
        val processes = listOf(
            MeminfoParser.ProcessSample("com.example.reader", 300, Kibibytes(50_000L)),
            MeminfoParser.ProcessSample(
                "com.google.android.webview:sandboxed_process0",
                301,
                Kibibytes(70_000L),
            ),
        )

        val groups = groupByOwner(
            processes = processes,
            hostPackageOfPid = mapOf(301 to "com.example.reader"),
        ) { labels[it] }

        assertEquals(1, groups.size)
        assertEquals("com.example.reader", groups[0].owner)
        assertEquals("Reader", groups[0].label)
        assertEquals(Kibibytes(120_000L), groups[0].pss)
        assertEquals(listOf(301, 300), groups[0].members.map { it.pid })
    }
}
