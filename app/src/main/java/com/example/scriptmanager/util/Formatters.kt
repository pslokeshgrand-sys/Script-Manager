package com.example.scriptmanager.util

import java.util.Locale
import kotlin.math.abs

object Formatters {

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }

    fun formatRelativeTime(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val diff = abs(nowMillis - timestampMillis)
        val minutes = diff / 60_000L
        val hours = minutes / 60L
        val days = hours / 24L
        return when {
            diff < 60_000L -> "just now"
            minutes < 60L -> "${minutes}m ago"
            hours < 24L -> "${hours}h ago"
            else -> "${days}d ago"
        }
    }

    fun formatWithLineNumbers(content: String): String {
        if (content.isEmpty()) return ""
        val lines = content.split("\n")
        val width = lines.size.toString().length.coerceAtLeast(2)
        return buildString(content.length + lines.size * (width + 4)) {
            lines.forEachIndexed { index, line ->
                val number = (index + 1).toString().padStart(width, ' ')
                append(number)
                append("  ")
                append(line)
                if (index < lines.lastIndex) append('\n')
            }
        }
    }

    fun normalizeLineEndings(content: String): String {
        return content.replace("\r\n", "\n").replace("\r", "\n")
    }

    fun countLines(content: String): Int {
        if (content.isEmpty()) return 0
        val normalized = normalizeLineEndings(content).trimEnd('\n')
        if (normalized.isEmpty()) return 0
        return normalized.count { it == '\n' } + 1
    }

    fun sanitizeFileName(rawName: String): String {
        val base = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.', '_')
        if (base.isEmpty()) return "script.sh"
        return if (base.endsWith(".sh", ignoreCase = true)) {
            base
        } else {
            "$base.sh"
        }
    }

    fun isShellScriptName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        return name.trim().endsWith(".sh", ignoreCase = true)
    }

    fun escapeSingleQuotesForShell(value: String): String {
        return value.replace("'", "'\"'\"'")
    }
}
