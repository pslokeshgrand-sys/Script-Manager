package com.example.scriptmanager.util

import android.content.Context
import androidx.core.content.edit

object AppPreferences {

    private const val PREFS_NAME = "script_manager_settings"
    private const val KEY_DEFAULT_PERMISSION = "default_permission"
    private const val KEY_DEPLOY_DIR = "deploy_dir"
    private const val KEY_DEFAULT_TIMEOUT = "default_timeout_seconds"
    private const val KEY_DEFAULT_MOUNT_MASTER = "default_mount_master"
    private const val KEY_TERMINAL_HISTORY = "terminal_command_history"
    private const val MAX_TERMINAL_HISTORY = 50

    const val PERMISSION_700 = "700"
    const val PERMISSION_755 = "755"
    const val DEFAULT_DEPLOY_DIR = "/data/local/tmp"

    fun getDefaultPermission(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_DEFAULT_PERMISSION, PERMISSION_700) ?: PERMISSION_700
        return if (raw == PERMISSION_700 || raw == PERMISSION_755) raw else PERMISSION_700
    }

    fun setDefaultPermission(context: Context, mode: String) {
        val sanitized = if (mode == PERMISSION_755) PERMISSION_755 else PERMISSION_700
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_DEFAULT_PERMISSION, sanitized)
        }
    }

    fun getDeployDir(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_DEPLOY_DIR, DEFAULT_DEPLOY_DIR)
            ?.trim()
            ?.trimEnd('/')
            ?.ifBlank { DEFAULT_DEPLOY_DIR }
            ?: DEFAULT_DEPLOY_DIR
    }

    fun setDeployDir(context: Context, path: String) {
        val clean = path.trim().trimEnd('/').ifBlank { DEFAULT_DEPLOY_DIR }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_DEPLOY_DIR, clean)
        }
    }

    fun getDefaultTimeoutSeconds(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_DEFAULT_TIMEOUT, 0).coerceIn(0, 3600)
    }

    fun setDefaultTimeoutSeconds(context: Context, seconds: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_DEFAULT_TIMEOUT, seconds.coerceIn(0, 3600))
        }
    }

    fun isDefaultMountMaster(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_DEFAULT_MOUNT_MASTER, false)
    }

    fun setDefaultMountMaster(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_DEFAULT_MOUNT_MASTER, enabled)
        }
    }

    fun getTerminalHistory(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_TERMINAL_HISTORY, "")
            .orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun addTerminalHistory(context: Context, command: String) {
        val trimmed = command.trim()
        if (trimmed.isEmpty() || trimmed.contains("\n")) return
        val updated = (listOf(trimmed) + getTerminalHistory(context).filterNot { it == trimmed })
            .take(MAX_TERMINAL_HISTORY)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_TERMINAL_HISTORY, updated.joinToString("\n"))
        }
    }

    fun clearTerminalHistory(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            remove(KEY_TERMINAL_HISTORY)
        }
    }
}
