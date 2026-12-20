package dev.collinsthomas.memhogs.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ProcessNamesTest {

    @Test
    fun stripsOwnerColonPrefixWhenSuffixIsNonEmpty() {
        assertEquals(
            "sandboxed_process0",
            nameWithinGroup("com.android.chrome:sandboxed_process0", "com.android.chrome"),
        )
        assertEquals(
            "remote:worker",
            nameWithinGroup("com.example.app:remote:worker", "com.example.app"),
        )
    }

    @Test
    fun preservesMainProcessTrailingColonAndUnrelatedNames() {
        assertEquals("com.android.chrome", nameWithinGroup("com.android.chrome", "com.android.chrome"))
        assertEquals("com.android.chrome:", nameWithinGroup("com.android.chrome:", "com.android.chrome"))
        assertEquals(
            "com.google.android.webview:sandboxed_process0",
            nameWithinGroup("com.google.android.webview:sandboxed_process0", "com.example.reader"),
        )
        assertEquals("surfaceflinger", nameWithinGroup("surfaceflinger", "surfaceflinger"))
    }
}
