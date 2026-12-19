package com.example.scriptmanager.data

import com.example.scriptmanager.data.model.RootEnvironment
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
        "/debug_ramdisk/su",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su",
        "/data/local/su",
        "/data/local/bin/su",
        "/data/local/xbin/su",
        "/magisk/.core/bin/su"
    )

    private val knownBusyBoxLocations = listOf(
        "/data/adb/magisk/busybox",
        "/data/adb/ksu/bin/busybox",
        "/data/adb/ap/bin/busybox",
        "/system/xbin/busybox",
        "/system/bin/busybox",
        "/sbin/busybox",
        "/vendor/bin/busybox"
    )

    fun findSuBinary(): String? {
        val candidates = LinkedHashSet<String>()
        candidates.addAll(extraSearchPaths)
        candidates.addAll(knownSuLocations)
        appendFromPath(candidates, "su")
        return firstExecutable(candidates)
    }

    fun findBusyBoxBinary(): String? {
        val candidates = LinkedHashSet<String>()
        candidates.addAll(knownBusyBoxLocations)
        appendFromPath(candidates, "busybox")
        return firstExecutable(candidates)
    }

    suspend fun detectPassive(): RootStatus = withContext(Dispatchers.IO) {
        val suPath = findSuBinary()
        val env = RootEnvironment(
            solution = guessSolutionFromPath(suPath),
            busyBoxPath = findBusyBoxBinary(),
            seLinuxMode = readSeLinuxPassive()
        )
        if (suPath != null) {
            RootStatus.Available(suPath, env)
        } else {
            RootStatus.NotFound(env)
        }
    }

    suspend fun verifyRootAccess(): RootStatus = withContext(Dispatchers.IO) {
        val suPath = findSuBinary() ?: return@withContext RootStatus.NotFound(
            RootEnvironment(
                busyBoxPath = findBusyBoxBinary(),
                seLinuxMode = readSeLinuxPassive()
            )
        )

        val idOutput = runCommand(listOf(suPath, "-c", "id"))
        if (idOutput == null || !idOutput.second.contains("uid=0") || idOutput.first != 0) {
            val env = RootEnvironment(
                solution = guessSolutionFromPath(suPath),
                busyBoxPath = findBusyBoxBinary(),
                seLinuxMode = readSeLinuxPassive()
            )
            return@withContext RootStatus.Denied(suPath, env)
        }

        val suVersion = runCommand(listOf(suPath, "-v"), timeoutSeconds = 4L)
            ?.takeIf { it.first == 0 }
            ?.second
            ?.lineSequence()
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val probeScript = buildString {
            append("echo SOL_KSU=$([ -d /data/adb/ksu ] && echo 1 || echo 0); ")
            append("echo SOL_AP=$([ -d /data/adb/ap ] && echo 1 || echo 0); ")
            append("echo SOL_MAGISK=$([ -d /data/adb/magisk ] && echo 1 || echo 0); ")
            append("echo SE=$(getenforce 2>/dev/null || echo ''); ")
            append("BB=''; ")
            append("for p in /data/adb/magisk/busybox /data/adb/ksu/bin/busybox /data/adb/ap/bin/busybox /system/xbin/busybox /system/bin/busybox; do ")
            append("if [ -x \"\$p\" ]; then BB=\"\$p\"; break; fi; done; ")
            append("if [ -z \"\$BB\" ]; then BB=$(command -v busybox 2>/dev/null || echo ''); fi; ")
            append("echo BB=\$BB")
        }

        val probeMap = mutableMapOf<String, String>()
        val probeOut = runCommand(listOf(suPath, "-c", probeScript), timeoutSeconds = 6L)
        if (probeOut != null && probeOut.first == 0) {
            probeOut.second.lineSequence().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    probeMap[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
                }
            }
        }

        val solution = when {
            suVersion?.contains("KernelSU", ignoreCase = true) == true ||
                probeMap["SOL_KSU"] == "1" -> "KernelSU"
            suVersion?.contains("APatch", ignoreCase = true) == true ||
                probeMap["SOL_AP"] == "1" -> "APatch"
            suVersion?.contains("MAGISK", ignoreCase = true) == true ||
                probeMap["SOL_MAGISK"] == "1" -> "Magisk"
            suVersion?.contains("SUPERSU", ignoreCase = true) == true -> "SuperSU"
            else -> guessSolutionFromPath(suPath) ?: "Generic su"
        }

        val busyBox = probeMap["BB"]?.takeIf { it.isNotBlank() } ?: findBusyBoxBinary()
        val seLinux = probeMap["SE"]?.takeIf { it.isNotBlank() } ?: readSeLinuxPassive()

        RootStatus.Granted(
            suPath = suPath,
            environment = RootEnvironment(
                solution = solution,
                suVersion = suVersion,
                busyBoxPath = busyBox,
                seLinuxMode = seLinux
            )
        )
    }

    private fun readSeLinuxPassive(): String? {
        val result = runCommand(listOf("getenforce"), timeoutSeconds = 2L) ?: return null
        if (result.first != 0) return null
        return result.second.trim().takeIf {
            it.equals("Enforcing", ignoreCase = true) ||
                it.equals("Permissive", ignoreCase = true) ||
                it.equals("Disabled", ignoreCase = true)
        }
    }

    private fun guessSolutionFromPath(suPath: String?): String? {
        if (suPath == null) return null
        return when {
            suPath.contains("/ksu/", ignoreCase = true) -> "KernelSU"
            suPath.contains("/ap/", ignoreCase = true) -> "APatch"
            suPath.contains("magisk", ignoreCase = true) || suPath.contains("debug_ramdisk") -> "Magisk"
            else -> "su binary"
        }
    }

    private fun appendFromPath(target: MutableSet<String>, binaryName: String) {
        val envPath = System.getenv("PATH") ?: return
        envPath.split(File.pathSeparator).forEach { dir ->
            if (dir.isNotBlank()) {
                target.add("$dir/$binaryName")
            }
        }
    }

    private fun firstExecutable(candidates: Collection<String>): String? {
        return candidates.firstOrNull { path ->
            try {
                val file = File(path)
                file.exists() && file.canExecute()
            } catch (_: SecurityException) {
                false
            }
        }
    }

    private fun runCommand(
        command: List<String>,
        timeoutSeconds: Long = VERIFY_TIMEOUT_SECONDS
    ): Pair<Int, String>? {
        var process: Process? = null
        return try {
            process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()

            val completed = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!completed) {
                process.destroyForcibly()
                return null
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.exitValue() to output
        } catch (_: Exception) {
            null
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
