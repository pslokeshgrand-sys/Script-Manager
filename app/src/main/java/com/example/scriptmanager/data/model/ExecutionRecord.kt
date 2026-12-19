package com.example.scriptmanager.data.model

data class ExecutionRecord(
    val id: String,
    val scriptId: String,
    val scriptName: String,
    val startedAtMillis: Long,
    val durationMillis: Long,
    val exitCode: Int,
    val asRoot: Boolean,
    val wasStopped: Boolean,
    val timedOut: Boolean = false,
    val args: String = "",
    val logPreview: String = ""
)
