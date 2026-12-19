package com.example.scriptmanager.data.model

data class ScriptItem(
    val id: String,
    val displayName: String,
    val storedFileName: String,
    val sizeBytes: Long,
    val lineCount: Int,
    val importedAtMillis: Long,
    val isTrusted: Boolean = false,
    val useRoot: Boolean = false,
    val lastRunAtMillis: Long? = null,
    val lastExitCode: Int? = null,
    val wasStopped: Boolean = false
)
