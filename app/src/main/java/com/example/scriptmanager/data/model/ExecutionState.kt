package com.example.scriptmanager.data.model

sealed class ExecutionPhase {
    data object Idle : ExecutionPhase()
    data class Running(
        val scriptId: String,
        val asRoot: Boolean,
        val startedAtMillis: Long = System.currentTimeMillis()
    ) : ExecutionPhase()
    data class Finished(
        val scriptId: String,
        val exitCode: Int,
        val durationMillis: Long,
        val wasStopped: Boolean,
        val timedOut: Boolean = false
    ) : ExecutionPhase()
}

data class ExecutionSnapshot(
    val scriptId: String? = null,
    val phase: ExecutionPhase = ExecutionPhase.Idle,
    val logs: List<LogEntry> = emptyList()
) {
    val isRunning: Boolean
        get() = phase is ExecutionPhase.Running

    fun isRunningScript(targetId: String): Boolean {
        val current = phase
        return current is ExecutionPhase.Running && current.scriptId == targetId
    }
}
