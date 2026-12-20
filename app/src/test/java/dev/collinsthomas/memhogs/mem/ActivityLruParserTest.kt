package dev.collinsthomas.memhogs.mem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityLruParserTest {

    @Test
    fun emptyInputReturnsEmptyMap() {
        assertTrue(ActivityLruParser.hostUidsOfIsolatedProcesses("").isEmpty())
    }

    @Test
    fun parsesAndroid15LruIsolatedProcessesAcrossUsers() {
        val android15LruFixture = """
            ACTIVITY MANAGER LRU PROCESSES (dumpsys activity lru)
              LRU list (size 4):
                #3: top  T /TOP  trm: 0 1842:com.android.chrome/u0a210 act:activities
                #2: vis  B /BFGS trm: 0 4901:com.google.android.webview:sandboxed_process0/u0a364i961 svc:bound
                #1: cch  B /CAC  trm: 0 8120:com.android.chrome:sandboxed_process1/u10a123i4 svc:bound
                #0: prcp F /PER  trm: 0 1012:system/1000
        """.trimIndent()

        val hostUids = ActivityLruParser.hostUidsOfIsolatedProcesses(android15LruFixture)

        assertEquals(
            mapOf(
                4901 to 10_364,
                8120 to 1_010_123,
            ),
            hostUids,
        )
    }

    @Test
    fun parsesIsolatedTokenAtStartOfInputWithoutLeadingSpace() {
        val raw = "777:com.google.android.webview:sandboxed_process0/u0a42i7"
        assertEquals(mapOf(777 to 10_042), ActivityLruParser.hostUidsOfIsolatedProcesses(raw))
    }

    @Test
    fun rejectsMalformedOrNonIsolatedTokens() {
        val raw = """
            100:com.example.normal/u0a10
            101:com.example.suffix/u0a10i5foo
            102:com.example.missingiso/u0a10i
            999999999999:com.example.overflowpid/u0a10i1
            103:com.example.overflowapp/u0a999999999999i1
            nocolon/u0a10i2
        """.trimIndent()

        assertTrue(ActivityLruParser.hostUidsOfIsolatedProcesses(raw).isEmpty())
    }
}
