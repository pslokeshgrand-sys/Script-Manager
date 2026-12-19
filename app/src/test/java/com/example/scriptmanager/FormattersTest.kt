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
    fun buildLineNumbersOnly_generatesExpectedGutter() {
        assertEquals(" 1\n 2\n 3", Formatters.buildLineNumbersOnly(3))
    }

    @Test
    fun formatFileSize_formatsBytesKbAndMb() {
        assertEquals("512 B", Formatters.formatFileSize(512L))
        assertEquals("2.0 KB", Formatters.formatFileSize(2048L))
        assertEquals("1.00 MB", Formatters.formatFileSize(1024L * 1024L))
    }

    @Test
    fun formatDuration_formatsMsSecondsAndMinutes() {
        assertEquals("450 ms", Formatters.formatDuration(450L))
        assertEquals("2.50 s", Formatters.formatDuration(2500L))
        assertEquals("1m 5s", Formatters.formatDuration(65_000L))
    }

    @Test
    fun escapeSingleQuotesForShell_escapesSafely() {
        assertEquals("it'\"'\"'s.sh", Formatters.escapeSingleQuotesForShell("it's.sh"))
    }

    @Test
    fun sha256Hex_computesKnownDigest() {
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            Formatters.sha256Hex("hello")
        )
        assertEquals("2cf24dba5fb0", Formatters.shortHash(Formatters.sha256Hex("hello")))
    }

    @Test
    fun parseEnvVars_parsesValidLinesAndSkipsInvalidOrComments() {
        val raw = """
            # comment line
            FOO=bar
            BAZ=hello=world
            1INVALID=nope
            EMPTY=
        """.trimIndent()
        val env = Formatters.parseEnvVars(raw)
        assertEquals(mapOf("FOO" to "bar", "BAZ" to "hello=world", "EMPTY" to ""), env)
    }

    @Test
    fun tokenizeArgs_handlesQuotesAndEscapes() {
        val args = Formatters.tokenizeArgs("--flag \"hello world\" 'a b' c\\ d")
        assertEquals(listOf("--flag", "hello world", "a b", "c d"), args)
    }
}
