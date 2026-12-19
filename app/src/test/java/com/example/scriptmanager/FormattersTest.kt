package com.example.scriptmanager

import com.example.scriptmanager.util.Formatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersTest {

    @Test
    fun sanitizeFileName_stripsTraversalAndAddsExtension() {
        assertEquals("my_script.sh", Formatters.sanitizeFileName("../dir/my script"))
        assertEquals("backup.sh", Formatters.sanitizeFileName("/storage/emulated/0/backup.sh"))
        assertEquals("script.sh", Formatters.sanitizeFileName("   "))
    }

    @Test
    fun isShellScriptName_detectsExtensionCaseInsensitively() {
        assertTrue(Formatters.isShellScriptName("cleanup.sh"))
        assertTrue(Formatters.isShellScriptName("INSTALL.SH"))
        assertFalse(Formatters.isShellScriptName("notes.txt"))
        assertFalse(Formatters.isShellScriptName(null))
    }

    @Test
    fun normalizeAndCountLines_handlesCrLf() {
        val raw = "#!/system/bin/sh\r\necho one\r\necho two\r\n"
        val normalized = Formatters.normalizeLineEndings(raw)
        assertEquals("#!/system/bin/sh\necho one\necho two\n", normalized)
        assertEquals(3, Formatters.countLines(normalized))
    }

    @Test
    fun formatWithLineNumbers_padsNumbersEvenly() {
        val numbered = Formatters.formatWithLineNumbers("echo a\necho b")
        assertEquals(" 1  echo a\n 2  echo b", numbered)
    }

    @Test
    fun formatFileSize_formatsBytesKbAndMb() {
        assertEquals("512 B", Formatters.formatFileSize(512L))
        assertEquals("2.0 KB", Formatters.formatFileSize(2048L))
        assertEquals("1.00 MB", Formatters.formatFileSize(1024L * 1024L))
    }

    @Test
    fun escapeSingleQuotesForShell_escapesSafely() {
        assertEquals("it'\"'\"'s.sh", Formatters.escapeSingleQuotesForShell("it's.sh"))
    }
}
