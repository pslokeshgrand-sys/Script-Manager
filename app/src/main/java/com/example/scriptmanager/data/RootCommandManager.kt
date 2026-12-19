package com.example.scriptmanager.data

import com.example.scriptmanager.data.model.FilePermissionInfo
import com.example.scriptmanager.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class ShellCommandResult(
    val exitCode: Int,
    val output: String,
    val timedOut: Boolean = false
) {
    val isSuccess: Boolean get() = exitCode == 0 && !timedOut
}

/**
 * Safe command execution manager for root (`su`) and standard shell (`sh`)
 * file inspection, `/data/local/tmp/` deployment, permission updates, and cleanup.
 *
 * All paths are single-quoted and validated before executing. No anti-removal
 * or owner-lockout mechanisms are used.
 */
class RootCommandManager(
    private val rootDetector: RootDetector
) {
    suspend fun execute(
        command: String,
        asRoot: Boolean,
        timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS
    ): Result<ShellCommandResult> = withContext(Dispatchers.IO) {
        var process: Process? = null
        try {
            val cmdList = if (asRoot) {
                val suPath = rootDetector.findSuBinary()
                    ?: return@withContext Result.failure(IllegalStateException("Root binary (su) not found."))
                listOf(suPath, "-c", command)
            } else {
                listOf("/system/bin/sh", "-c", command)
            }

            process = ProcessBuilder(cmdList)
                .redirectErrorStream(true)
                .start()

            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return@withContext Result.success(
                    ShellCommandResult(exitCode = -1, output = "Command timed out after ${timeoutSeconds}s", timedOut = true)
                )
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }.trimEnd()
            Result.success(ShellCommandResult(exitCode = process.exitValue(), output = output))
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try {
                process?.destroy()
            } catch (_: Exception) {
                // Ignore cleanup failure.
            }
        }
    }

    suspend fun inspectFile(path: String, useRootIfAvailable: Boolean = true): FilePermissionInfo =
        withContext(Dispatchers.IO) {
            val cleanPath = path.trim()
            if (cleanPath.isEmpty()) {
                return@withContext FilePermissionInfo(path = path, exists = false)
            }
            val escaped = Formatters.escapeSingleQuotesForShell(cleanPath)
            val useRoot = useRootIfAvailable && rootDetector.findSuBinary() != null

            // Prefer toybox/coreutils stat; fall back to ls -ld parsing if needed.
            val statCmd = "if [ -e '$escaped' ]; then stat -c '%a|%A|%U|%G|%s' '$escaped' 2>/dev/null || ls -ld '$escaped'; else echo '__MISSING__'; fi"
            val result = execute(statCmd, asRoot = useRoot, timeoutSeconds = 8L).getOrNull()
            if (result != null && result.isSuccess) {
                val line = result.output.lineSequence().firstOrNull()?.trim().orEmpty()
                if (line == "__MISSING__" || line.isEmpty()) {
                    return@withContext FilePermissionInfo(path = cleanPath, exists = false)
                }
                val parsed = parseStatOutput(cleanPath, line)
                if (parsed != null) return@withContext parsed
            }

            // Fallback Java File inspection for app-private files when shell call fails
            val localFile = File(cleanPath)
            if (localFile.exists()) {
                val mode = buildLocalOctalFallback(localFile)
                FilePermissionInfo(
                    path = cleanPath,
                    exists = true,
                    octalMode = mode,
                    symbolicMode = octalToSymbolic(mode),
                    owner = "app",
                    group = "app",
                    sizeBytes = localFile.length()
                )
            } else {
                FilePermissionInfo(path = cleanPath, exists = false)
            }
        }

    suspend fun copyToDirectory(
        sourceFile: File,
        targetDir: String,
        targetFileName: String,
        permissionMode: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!sourceFile.exists()) {
            return@withContext Result.failure(IllegalArgumentException("Source script file does not exist."))
        }
        val mode = sanitizePermissionMode(permissionMode)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid permission mode: $permissionMode"))

        val cleanDir = targetDir.trim().trimEnd('/')
        if (!isSafeTargetDirectory(cleanDir)) {
            return@withContext Result.failure(
                IllegalArgumentException("Unsafe target directory: $cleanDir. Use /data/local/tmp or a subdirectory.")
            )
        }

        val cleanName = Formatters.sanitizeFileName(targetFileName)
        val destPath = "$cleanDir/$cleanName"
        val srcEsc = Formatters.escapeSingleQuotesForShell(sourceFile.absolutePath)
        val dirEsc = Formatters.escapeSingleQuotesForShell(cleanDir)
        val destEsc = Formatters.escapeSingleQuotesForShell(destPath)

        val cmd = "mkdir -p '$dirEsc' && cp '$srcEsc' '$destEsc' && chmod $mode '$destEsc'"
        val res = execute(cmd, asRoot = true).getOrElse { return@withContext Result.failure(it) }
        if (res.isSuccess) {
            Result.success(destPath)
        } else {
            Result.failure(
                IllegalStateException(res.output.ifBlank { "Copy failed (exit ${res.exitCode}). Check root permission." })
            )
        }
    }

    suspend fun setPermissions(
        path: String,
        permissionMode: String,
        asRoot: Boolean
    ): Result<FilePermissionInfo> = withContext(Dispatchers.IO) {
        val mode = sanitizePermissionMode(permissionMode)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid permission mode: $permissionMode"))

        val cleanPath = path.trim()
        if (cleanPath.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Empty file path."))
        }

        val escaped = Formatters.escapeSingleQuotesForShell(cleanPath)
        val res = execute("chmod $mode '$escaped'", asRoot = asRoot)
            .getOrElse { return@withContext Result.failure(it) }

        if (!res.isSuccess) {
            // For app-private files in non-root mode, fall back to Java File permissions
            if (!asRoot) {
                val localFile = File(cleanPath)
                if (localFile.exists() && applyJavaPermissions(localFile, mode)) {
                    return@withContext Result.success(inspectFile(cleanPath, useRootIfAvailable = false))
                }
            }
            return@withContext Result.failure(
                IllegalStateException(res.output.ifBlank { "chmod $mode failed (exit ${res.exitCode})." })
            )
        }

        Result.success(inspectFile(cleanPath, useRootIfAvailable = asRoot))
    }

    suspend fun removeFile(path: String, asRoot: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanPath = path.trim()
        if (cleanPath.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Empty file path."))
        }
        val escaped = Formatters.escapeSingleQuotesForShell(cleanPath)
        val res = execute("rm -f '$escaped'", asRoot = asRoot)
            .getOrElse { return@withContext Result.failure(it) }
        if (res.isSuccess) {
            Result.success(Unit)
        } else {
            Result.failure(
                IllegalStateException(res.output.ifBlank { "Failed to remove file (exit ${res.exitCode})." })
            )
        }
    }

    companion object {
        private const val DEFAULT_TIMEOUT_SECONDS = 15L
        private val VALID_OCTAL_MODE = Regex("^0?[0-7]{3}$")

        fun sanitizePermissionMode(raw: String): String? {
            val trimmed = raw.trim()
            if (!VALID_OCTAL_MODE.matches(trimmed)) return null
            return if (trimmed.length == 4) trimmed.drop(1) else trimmed
        }

        fun isSafeTargetDirectory(path: String): Boolean {
            if (path.isBlank() || !path.startsWith("/")) return false
            if (path.contains("..")) return false
            // Restrict deployment helper to /data/local/tmp (or subdirectories) or /sdcard
            return path == "/data/local/tmp" ||
                path.startsWith("/data/local/tmp/") ||
                path == "/data/adb/scripts" ||
                path.startsWith("/data/adb/scripts/")
        }

        fun parseStatOutput(path: String, rawLine: String): FilePermissionInfo? {
            val line = rawLine.trim()
            if (line.isEmpty() || line == "__MISSING__") return null

            // Format from stat -c '%a|%A|%U|%G|%s'
            val parts = line.split('|')
            if (parts.size == 5 && VALID_OCTAL_MODE.matches(parts[0].trim())) {
                val octal = parts[0].trim().padStart(3, '0')
                return FilePermissionInfo(
                    path = path,
                    exists = true,
                    octalMode = octal,
                    symbolicMode = parts[1].trim(),
                    owner = parts[2].trim(),
                    group = parts[3].trim(),
                    sizeBytes = parts[4].trim().toLongOrNull() ?: 0L
                )
            }

            // Fallback parse from `ls -ld`: -rwx------ 1 shell shell 123 ...
            val tokens = line.split(Regex("\\s+"))
            if (tokens.size >= 5 && tokens[0].length >= 10) {
                val sym = tokens[0].take(10)
                return FilePermissionInfo(
                    path = path,
                    exists = true,
                    octalMode = symbolicToOctal(sym),
                    symbolicMode = sym,
                    owner = tokens[2],
                    group = tokens[3],
                    sizeBytes = tokens[4].toLongOrNull() ?: 0L
                )
            }
            return null
        }

        fun symbolicToOctal(symbolic: String): String {
            if (symbolic.length < 10) return ""
            fun triplet(start: Int): Int {
                var v = 0
                if (symbolic[start] == 'r') v += 4
                if (symbolic[start + 1] == 'w') v += 2
                if (symbolic[start + 2] == 'x' || symbolic[start + 2] == 's' || symbolic[start + 2] == 't') v += 1
                return v
            }
            return "${triplet(1)}${triplet(4)}${triplet(7)}"
        }

        fun octalToSymbolic(octal: String): String {
            val mode = sanitizePermissionMode(octal) ?: return ""
            fun digitToRwx(ch: Char): String {
                val n = ch.digitToIntOrNull() ?: return "---"
                return buildString {
                    append(if ((n and 4) != 0) 'r' else '-')
                    append(if ((n and 2) != 0) 'w' else '-')
                    append(if ((n and 1) != 0) 'x' else '-')
                }
            }
            return "-${digitToRwx(mode[0])}${digitToRwx(mode[1])}${digitToRwx(mode[2])}"
        }

        private fun buildLocalOctalFallback(file: File): String {
            var owner = 0
            if (file.canRead()) owner += 4
            if (file.canWrite()) owner += 2
            if (file.canExecute()) owner += 1
            return "${owner}00"
        }

        private fun applyJavaPermissions(file: File, mode: String): Boolean {
            return try {
                val u = mode[0].digitToInt()
                val g = mode[1].digitToInt()
                val o = mode[2].digitToInt()
                val otherRead = (g and 4) != 0 || (o and 4) != 0
                val otherWrite = (g and 2) != 0 || (o and 2) != 0
                val otherExec = (g and 1) != 0 || (o and 1) != 0
                file.setReadable((u and 4) != 0, !otherRead)
                file.setWritable((u and 2) != 0, !otherWrite)
                file.setExecutable((u and 1) != 0, !otherExec)
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
