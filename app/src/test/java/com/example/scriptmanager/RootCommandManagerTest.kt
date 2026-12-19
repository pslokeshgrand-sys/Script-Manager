package com.example.scriptmanager

import com.example.scriptmanager.data.RootCommandManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RootCommandManagerTest {

    @Test
    fun sanitizePermissionMode_acceptsValidOctalModes() {
        assertEquals("700", RootCommandManager.sanitizePermissionMode("700"))
        assertEquals("755", RootCommandManager.sanitizePermissionMode("0755"))
        assertNull(RootCommandManager.sanitizePermissionMode("7777"))
        assertNull(RootCommandManager.sanitizePermissionMode("rwx"))
    }

    @Test
    fun isSafeTargetDirectory_allowsTmpAndRejectsTraversal() {
        assertTrue(RootCommandManager.isSafeTargetDirectory("/data/local/tmp"))
        assertTrue(RootCommandManager.isSafeTargetDirectory("/data/local/tmp/scripts"))
        assertTrue(RootCommandManager.isSafeTargetDirectory("/data/adb/scripts"))
        assertFalse(RootCommandManager.isSafeTargetDirectory("/data/local/tmp/../system"))
        assertFalse(RootCommandManager.isSafeTargetDirectory("/system/bin"))
    }

    @Test
    fun parseStatOutput_parsesStatAndLsFormats() {
        val fromStat = RootCommandManager.parseStatOutput(
            "/data/local/tmp/test.sh",
            "700|-rwx------ |root|root|128"
        )
        assertEquals("700", fromStat?.octalMode)
        assertEquals("root:root", fromStat?.ownerGroup)
        assertEquals(128L, fromStat?.sizeBytes)

        val fromLs = RootCommandManager.parseStatOutput(
            "/data/local/tmp/test.sh",
            "-rwxr-xr-x 1 shell shell 256 2026-12-19 13:00 test.sh"
        )
        assertEquals("755", fromLs?.octalMode)
        assertEquals("shell:shell", fromLs?.ownerGroup)
        assertEquals(256L, fromLs?.sizeBytes)
    }

    @Test
    fun octalAndSymbolicConversions_match() {
        assertEquals("-rwx------", RootCommandManager.octalToSymbolic("700"))
        assertEquals("-rwxr-xr-x", RootCommandManager.octalToSymbolic("755"))
        assertEquals("700", RootCommandManager.symbolicToOctal("-rwx------"))
        assertEquals("755", RootCommandManager.symbolicToOctal("-rwxr-xr-x"))
    }
}
