package com.example.scriptmanager.util

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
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

    fun formatDuration(millis: Long): String {
        if (millis < 1000L) return "${millis} ms"
        val totalSeconds = millis / 1000.0
        if (totalSeconds < 60.0) return String.format(Locale.US, "%.2f s", totalSeconds)
        val mins = (millis / 60_000L)
        val secs = (millis % 60_000L) / 1000L
        return "${mins}m ${secs}s"
    }

    fun formatTimestamp(timestampMillis: Long): String {
        val sdf = SimpleDateFormat("MMM d, HH:mm:ss", Locale.US)
        return sdf.format(Date(timestampMillis))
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

    fun buildLineNumbersOnly(lineCount: Int): String {
        val count = lineCount.coerceAtLeast(1)
        val width = count.toString().length.coerceAtLeast(2)
        return buildString(count * (width + 1)) {
            for (i in 1..count) {
                append(i.toString().padStart(width, ' '))
                if (i < count) append('\n')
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

    fun sha256Hex(content: String): String {
        return sha256Hex(content.toByteArray(StandardCharsets.UTF_8))
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(digest.size * 2) {
            digest.forEach { b ->
                val v = b.toInt() and 0xFF
                append(HEX_CHARS[v ushr 4])
                append(HEX_CHARS[v and 0x0F])
            }
        }
    }

    fun shortHash(fullHash: String, length: Int = 12): String {
        return if (fullHash.length <= length) fullHash else fullHash.take(length)
    }

    fun parseEnvVars(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        val keyRegex = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx <= 0) return@forEach
            val key = trimmed.substring(0, eqIdx).trim()
            if (!keyRegex.matches(key)) return@forEach
            val value = trimmed.substring(eqIdx + 1)
            result[key] = value
        }
        return result
    }

    fun tokenizeArgs(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var escaped = false
        var hasToken = false

        for (c in raw) {
            if (escaped) {
                current.append(c)
                escaped = false
                hasToken = true
                continue
            }
            when {
                c == '\\' && !inSingle -> {
                    escaped = true
                    hasToken = true
                }
                c == '\'' && !inDouble -> {
                    inSingle = !inSingle
                    hasToken = true
                }
                c == '"' && !inSingle -> {
                    inDouble = !inDouble
                    hasToken = true
                }
                c.isWhitespace() && !inSingle && !inDouble -> {
                    if (hasToken) {
                        tokens.add(current.toString())
                        current.clear()
                        hasToken = false
                    }
                }
                else -> {
                    current.append(c)
                    hasToken = true
                }
            }
        }
        if (hasToken) {
            tokens.add(current.toString())
        }
        return tokens
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
