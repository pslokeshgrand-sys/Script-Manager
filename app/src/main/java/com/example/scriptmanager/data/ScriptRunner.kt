package com.example.scriptmanager.data

import com.example.scriptmanager.data.model.ExecutionPhase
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
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class ScriptRunner(
    private val onFinished: suspend (scriptId: String, exitCode: Int, wasStopped: Boolean) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(ExecutionSnapshot())
    val state: StateFlow<ExecutionSnapshot> = _state.asStateFlow()

    @Volatile
    private var activeProcess: Process? = null
    private var activeJob: Job? = null
    private val stopRequested = AtomicBoolean(false)

    fun start(
        scriptId: String,
        scriptFile: File,
        scriptName: String,
        asRoot: Boolean,
        suPath: String?
    ): Boolean {
        if (_state.value.isRunning) return false
        if (!scriptFile.exists()) {
            _state.value = ExecutionSnapshot(
                scriptId = scriptId,
                phase = ExecutionPhase.Finished(scriptId, exitCode = -1, durationMillis = 0L, wasStopped = false),
                logs = listOf(LogEntry(LogStream.STDERR, "Script file does not exist: ${scriptFile.name}"))
            )
            return false
        }

        stopRequested.set(false)
        val startTime = System.currentTimeMillis()
        val modeLabel = if (asRoot) "root (su)" else "standard shell (sh)"

        _state.value = ExecutionSnapshot(
            scriptId = scriptId,
            phase = ExecutionPhase.Running(scriptId, asRoot),
            logs = listOf(
                LogEntry(LogStream.SYSTEM, "Starting \"$scriptName\" in $modeLabel mode…")
            )
        )

        activeJob = scope.launch {
            var exitCode = -1
            try {
                val command = if (asRoot) {
                    val resolvedSu = suPath ?: throw IllegalStateException("Root binary (su) not found")
                    val escapedPath = Formatters.escapeSingleQuotesForShell(scriptFile.absolutePath)
                    listOf(resolvedSu, "-c", "sh '$escapedPath'")
                } else {
                    listOf("/system/bin/sh", scriptFile.absolutePath)
                }

                val process = ProcessBuilder(command)
                    .directory(scriptFile.parentFile)
                    .start()
                activeProcess = process

                val stdoutJob = launch {
                    readStream(process.inputStream, LogStream.STDOUT)
                }
                val stderrJob = launch {
                    readStream(process.errorStream, LogStream.STDERR)
                }

                exitCode = process.waitFor()
                joinAll(stdoutJob, stderrJob)
            } catch (e: Exception) {
                if (!stopRequested.get()) {
                    appendLog(LogStream.STDERR, e.message ?: "Execution failed")
                }
            } finally {
                activeProcess = null
                val wasStopped = stopRequested.get()
                val duration = (System.currentTimeMillis() - startTime).coerceAtLeast(0L)
                val finalMessage = if (wasStopped) {
                    "Execution stopped by user (${duration} ms)."
                } else {
                    "Finished with exit code $exitCode (${duration} ms)."
                }
                appendLog(LogStream.SYSTEM, finalMessage)

                _state.update { snapshot ->
                    snapshot.copy(
                        phase = ExecutionPhase.Finished(
                            scriptId = scriptId,
                            exitCode = exitCode,
                            durationMillis = duration,
                            wasStopped = wasStopped
                        )
                    )
                }
                onFinished(scriptId, exitCode, wasStopped)
            }
        }
        return true
    }

    fun stop() {
        val process = activeProcess ?: return
        if (!stopRequested.compareAndSet(false, true)) return

        appendLog(LogStream.SYSTEM, "Stop requested — terminating process…")
        scope.launch {
            try {
                process.destroy()
                delay(600L)
                if (activeProcess === process) {
                    process.destroyForcibly()
                }
            } catch (_: Exception) {
                // Process may already have exited.
            }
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
    }
}
