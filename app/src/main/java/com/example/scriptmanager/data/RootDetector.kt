package com.example.scriptmanager.data

import com.example.scriptmanager.data.model.RootStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

class RootDetector(
    private val extraSearchPaths: List<String> = emptyList()
) {
    private val knownSuLocations = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/data/local/su",
        "/data/local/bin/su",
        "/data/local/xbin/su",
        "/magisk/.core/bin/su"
    )

    fun findSuBinary(): String? {
        val candidates = LinkedHashSet<String>()
        candidates.addAll(extraSearchPaths)
        candidates.addAll(knownSuLocations)

        val envPath = System.getenv("PATH")
        if (!envPath.isNullOrBlank()) {
            envPath.split(File.pathSeparator).forEach { dir ->
                if (dir.isNotBlank()) {
                    candidates.add("$dir/su")
                }
            }
        }

        return candidates.firstOrNull { path ->
            try {
                val file = File(path)
                file.exists() && file.canExecute()
            } catch (_: SecurityException) {
                false
            }
        }
    }

    suspend fun detectPassive(): RootStatus = withContext(Dispatchers.IO) {
        val suPath = findSuBinary()
        if (suPath != null) {
            RootStatus.Available(suPath)
        } else {
            RootStatus.NotFound
        }
    }

    suspend fun verifyRootAccess(): RootStatus = withContext(Dispatchers.IO) {
        val suPath = findSuBinary() ?: return@withContext RootStatus.NotFound
        var process: Process? = null
        try {
            process = ProcessBuilder(suPath, "-c", "id")
                .redirectErrorStream(true)
                .start()

            val completed = process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!completed) {
                process.destroyForcibly()
                return@withContext RootStatus.Denied(suPath)
            }

            val output = process.inputStream.bufferedReader().use { it.readText() }
            if (process.exitValue() == 0 && output.contains("uid=0")) {
                RootStatus.Granted(suPath)
            } else {
                RootStatus.Denied(suPath)
            }
        } catch (_: Exception) {
            RootStatus.Denied(suPath)
        } finally {
            try {
                process?.destroy()
            } catch (_: Exception) {
                // Ignore cleanup failure.
            }
        }
    }

    companion object {
        private const val VERIFY_TIMEOUT_SECONDS = 10L
    }
}
