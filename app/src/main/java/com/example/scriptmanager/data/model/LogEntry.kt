package com.example.scriptmanager.data.model

enum class LogStream {
    STDOUT,
    STDERR,
    SYSTEM,
    STDIN
}

data class LogEntry(
    val stream: LogStream,
    val text: String,
    val timestampMillis: Long = System.currentTimeMillis()
)
