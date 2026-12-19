package com.example.scriptmanager.data

import com.example.scriptmanager.data.model.ExecutionPhase
import com.example.scriptmanager.data.model.ExecutionRecord
import com.example.scriptmanager.data.model.ExecutionSnapshot
import com.example.scriptmanager.data.model.LogEntry
import com.example.scriptmanager.data.model.LogStream
import com.example.scriptmanager.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class ScriptRunConfig(
    val argsRaw: String = "",
    val envVarsRaw: String = "",
    val workingDir: String = "",
    val mountMaster: Boolean = false,
    val timeoutSeconds: Int = 0
)

class ScriptRunner(
    private val onFinished: suspend (ExecutionRecord) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(ExecutionSnapshot())
    val state: StateFlow<ExecutionSnapshot> = _state.asStateFlow()

    @Volatile
    private var activeProcess: Process? = null
    @Volatile
    private var activeWriter: BufferedWriter? = null
    private var activeJob: Job? = null
    private var timeoutJob: Job? = null
    private val stopRequested = AtomicBoolean(false)
    private val timedOutFlag = AtomicBoolean(false)

    fun start(
        scriptId: String,
        scriptFile: File,
        scriptName: String,
        asRoot: Boolean,
        suPath: String?,
        config: ScriptRunConfig = ScriptRunConfig()
    ): Boolean {
        if (_state.value.isRunning) return false
        if (!scriptFile.exists()) {
            _state.value = ExecutionSnapshot(
                scriptId = scriptId,
                phase = ExecutionPhase.Finished(
                    scriptId = scriptId,
                    exitCode = -1,
                    durationMillis = 0L,
                    wasStopped = false
                ),
                logs = listOf(LogEntry(LogStream.STDERR, "Script file does not exist: ${scriptFile.name}"))
            )
            return false
        }

        stopRequested.set(false)
        timedOutFlag.set(false)
        val startTime = System.currentTimeMillis()
        val parsedArgs = Formatters.tokenizeArgs(config.argsRaw)
        val parsedEnv = Formatters.parseEnvVars(config.envVarsRaw)
        val modeLabel = buildString {
            append(if (asRoot) "root (su)" else "standard shell (sh)")
            if (asRoot && config.mountMaster) append(" [mount-master]")
        }

        val initialLogs = mutableListOf(
            LogEntry(LogStream.SYSTEM, "Starting \"$scriptName\" in $modeLabel mode…")
        )
        if (parsedArgs.isNotEmpty()) {
            initialLogs.add(LogEntry(LogStream.SYSTEM, "Args: ${config.argsRaw}"))
        }
        if (parsedEnv.isNotEmpty()) {
            initialLogs.add(LogEntry(LogStream.SYSTEM, "Env vars: ${parsedEnv.keys.joinToString(", ")}"))
        }
        if (config.timeoutSeconds > 0) {
            initialLogs.add(LogEntry(LogStream.SYSTEM, "Timeout: ${config.timeoutSeconds}s"))
        }

        _state.value = ExecutionSnapshot(
            scriptId = scriptId,
            phase = ExecutionPhase.Running(scriptId, asRoot, startTime),
            logs = initialLogs
        )

        activeJob = scope.launch {
            var exitCode = -1
            try {
                val resolvedDir = resolveWorkingDirectory(config.workingDir, scriptFile.parentFile)
                if (config.workingDir.isNotBlank() && resolvedDir?.absolutePath != File(config.workingDir).absolutePath) {
                    appendLog(
                        LogStream.SYSTEM,
                        "Working dir not found (${config.workingDir}); using ${resolvedDir?.absolutePath ?: "default"}."
                    )
                }

                val processBuilder = if (asRoot) {
                    val resolvedSu = suPath ?: throw IllegalStateException("Root binary (su) not found")
                    val shellCommand = buildRootShellCommand(
                        scriptFile = scriptFile,
                        workingDir = resolvedDir,
                        envVars = parsedEnv,
                        args = parsedArgs
                    )
                    val suCommand = buildList {
                        add(resolvedSu)
                        if (config.mountMaster) add("--mount-master")
                        add("-c")
                        add(shellCommand)
                    }
                    ProcessBuilder(suCommand)
                } else {
                    val shCommand = buildList {
                        add("/system/bin/sh")
                        add(scriptFile.absolutePath)
                        addAll(parsedArgs)
                    }
                    ProcessBuilder(shCommand).apply {
                        if (parsedEnv.isNotEmpty()) {
                            environment().putAll(parsedEnv)
                        }
                    }
                }

                if (resolvedDir != null) {
                    processBuilder.directory(resolvedDir)
                }

                val process = processBuilder.start()
                activeProcess = process
                activeWriter = BufferedWriter(
                    OutputStreamWriter(process.outputStream, StandardCharsets.UTF_8)
                )

                if (config.timeoutSeconds > 0) {
                    timeoutJob = launch {
                        delay(config.timeoutSeconds * 1000L)
                        if (activeProcess === process && timedOutFlag.compareAndSet(false, true)) {
                            appendLog(
                                LogStream.SYSTEM,
                                "Execution timed out after ${config.timeoutSeconds}s — terminating…"
                            )
                            terminateProcess(process)
                        }
                    }
                }

                val stdoutJob = launch {
                    readStream(process.inputStream, LogStream.STDOUT)
                }
                val stderrJob = launch {
                    readStream(process.errorStream, LogStream.STDERR)
                }

                exitCode = process.waitFor()
                joinAll(stdoutJob, stderrJob)
            } catch (e: Exception) {
                if (!stopRequested.get() && !timedOutFlag.get()) {
                    appendLog(LogStream.STDERR, e.message ?: "Execution failed")
                }
            } finally {
                timeoutJob?.cancel()
                timeoutJob = null
                try {
                    activeWriter?.close()
                } catch (_: Exception) {
                    // Ignore close error.
                }
                activeWriter = null
                activeProcess = null

                val wasStopped = stopRequested.get()
                val timedOut = timedOutFlag.get()
                val duration = (System.currentTimeMillis() - startTime).coerceAtLeast(0L)
                val finalMessage = when {
                    timedOut -> "Execution timed out (${Formatters.formatDuration(duration)})."
                    wasStopped -> "Execution stopped by user (${Formatters.formatDuration(duration)})."
                    else -> "Finished with exit code $exitCode (${Formatters.formatDuration(duration)})."
                }
                appendLog(LogStream.SYSTEM, finalMessage)

                val snapshotAfterLog = _state.updateAndGet { snapshot ->
                    snapshot.copy(
                        phase = ExecutionPhase.Finished(
                            scriptId = scriptId,
                            exitCode = exitCode,
                            durationMillis = duration,
                            wasStopped = wasStopped,
                            timedOut = timedOut
                        )
                    )
                }

                val record = ExecutionRecord(
                    id = UUID.randomUUID().toString(),
                    scriptId = scriptId,
                    scriptName = scriptName,
                    startedAtMillis = startTime,
                    durationMillis = duration,
                    exitCode = exitCode,
                    asRoot = asRoot,
                    wasStopped = wasStopped,
                    timedOut = timedOut,
                    args = config.argsRaw,
                    logPreview = formatPlainLogs(snapshotAfterLog.logs)
                )
                onFinished(record)
            }
        }
        return true
    }

    fun sendInput(line: String): Boolean {
        val writer = activeWriter ?: return false
        if (!_state.value.isRunning) return false
        appendLog(LogStream.STDIN, line)
        scope.launch {
            try {
                writer.write(line)
                writer.newLine()
                writer.flush()
            } catch (e: Exception) {
                appendLog(LogStream.STDERR, "Failed to send stdin: ${e.message ?: "stream closed"}")
            }
        }
        return true
    }

    fun stop() {
        val process = activeProcess ?: return
        if (!stopRequested.compareAndSet(false, true)) return

        appendLog(LogStream.SYSTEM, "Stop requested — terminating process…")
        scope.launch {
            terminateProcess(process)
        }
    }

    private suspend fun terminateProcess(process: Process) {
        try {
            try {
                activeWriter?.close()
            } catch (_: Exception) {
                // Ignore.
            }
            process.destroy()
            delay(600L)
            if (activeProcess === process) {
                process.destroyForcibly()
            }
        } catch (_: Exception) {
            // Process may already have exited.
        }
    }

    fun clearLogs(scriptId: String) {
        _state.update { current ->
            if (current.scriptId == scriptId && !current.isRunning) {
                ExecutionSnapshot(scriptId = scriptId)
            } else {
                current
            }
        }
    }

    private fun resolveWorkingDirectory(requested: String, fallback: File?): File? {
        if (requested.isNotBlank()) {
            val candidate = File(requested.trim())
            if (candidate.exists() && candidate.isDirectory) {
                return candidate
            }
        }
        return fallback
    }

    private fun buildRootShellCommand(
        scriptFile: File,
        workingDir: File?,
        envVars: Map<String, String>,
        args: List<String>
    ): String = buildString {
        if (workingDir != null) {
            append("cd '")
            append(Formatters.escapeSingleQuotesForShell(workingDir.absolutePath))
            append("' && ")
        }
        envVars.forEach { (key, value) ->
            append("export ")
            append(key)
            append("='")
            append(Formatters.escapeSingleQuotesForShell(value))
            append("'; ")
        }
        append("sh '")
        append(Formatters.escapeSingleQuotesForShell(scriptFile.absolutePath))
        append("'")
        args.forEach { arg ->
            append(" '")
            append(Formatters.escapeSingleQuotesForShell(arg))
            append("'")
        }
    }

    private fun readStream(inputStream: java.io.InputStream, stream: LogStream) {
        try {
            inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    appendLog(stream, line)
                }
            }
        } catch (_: Exception) {
            // Stream closed when process exits or is stopped.
        }
    }

    private fun appendLog(stream: LogStream, text: String) {
        _state.update { current ->
            if (current.logs.size >= MAX_LOG_LINES) {
                if (current.logs.size == MAX_LOG_LINES) {
                    current.copy(
                        logs = current.logs + LogEntry(
                            LogStream.SYSTEM,
                            "--- Log output truncated at $MAX_LOG_LINES lines ---"
                        )
                    )
                } else {
                    current
                }
            } else {
                current.copy(logs = current.logs + LogEntry(stream, text))
            }
        }
    }

    companion object {
        private const val MAX_LOG_LINES = 2000

        fun formatPlainLogs(entries: List<LogEntry>): String {
            return entries.joinToString("\n") { entry ->
                when (entry.stream) {
                    LogStream.STDOUT -> entry.text
                    LogStream.STDERR -> "[ERR] ${entry.text}"
                    LogStream.SYSTEM -> "[SYS] ${entry.text}"
                    LogStream.STDIN -> "[IN]  ${entry.text}"
                }
            }
        }
    }
}
