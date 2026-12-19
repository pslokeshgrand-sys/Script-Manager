package com.example.scriptmanager.data.model

enum class LogStream {
    STDOUT,
    STDERR,
    SYSTEM
}

data class LogEntry(
    val stream: LogStream,
    val text: String,
    val timestampMillis: Long = System.currentTimeMillis()
)
