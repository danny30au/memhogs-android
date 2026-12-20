package dev.collinsthomas.memhogs.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageNamesTest {

    @Test
    fun acceptsRealPackageNames() {
        val valid = listOf(
            "com.android.chrome",
            "com.google.android.gms",
            "org.mozilla.firefox_beta",
            "com.Example.App2",
        )
        for (name in valid) {
            assertTrue("Expected valid: $name", isValidPackageName(name))
            assertEquals(name, PackageName.parse(name).value)
            assertEquals(name, PackageName.parseOrNull(name)?.value)
        }
    }

    @Test
    fun rejectsNamesThatAreNotPackages() {
        val invalid = listOf(
            "system",
            "",
            " ",
            ".com.example",
            "com.example.",
            "com..example",
            "com.android.chrome:sandboxed_process0",
            "1com.example",
            "com.1example",
            " com.example",
            "com.example ",
        )
        for (name in invalid) {
            assertFalse("Expected invalid: $name", isValidPackageName(name))
            assertNull(PackageName.parseOrNull(name))
            assertThrows(IllegalArgumentException::class.java) {
                PackageName.parse(name)
            }
        }
    }

    @Test
    fun rejectsShellMetacharacters() {
        val invalid = listOf(
            "com.example; reboot",
            "com.example && rm -rf /sdcard",
            "com.example\$(id)",
            "com.example\n",
            "com.example\nreboot",
        )
        for (name in invalid) {
            assertFalse("Expected invalid: $name", isValidPackageName(name))
            assertNull(PackageName.parseOrNull(name))
        }
    }

    @Test
    fun rejectsOverlongPackageNames() {
        val maxLen = "a." + "b".repeat(253)
        val tooLong = "a." + "b".repeat(254)
        assertTrue(isValidPackageName(maxLen))
        assertFalse(isValidPackageName(tooLong))
        assertNull(PackageName.parseOrNull(tooLong))
    }
}
