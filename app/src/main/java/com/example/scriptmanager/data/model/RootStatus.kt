package com.example.scriptmanager.data.model

data class RootEnvironment(
    val solution: String? = null,
    val suVersion: String? = null,
    val busyBoxPath: String? = null,
    val seLinuxMode: String? = null
) {
    fun summary(): String {
        val parts = mutableListOf<String>()
        if (!solution.isNullOrBlank()) {
            parts.add(
                if (!suVersion.isNullOrBlank()) "$solution ($suVersion)" else solution
            )
        }
        parts.add(if (!busyBoxPath.isNullOrBlank()) "BusyBox ready" else "No BusyBox")
        if (!seLinuxMode.isNullOrBlank()) {
            parts.add("SELinux: $seLinuxMode")
        }
        return parts.joinToString(" • ")
    }
}

sealed class RootStatus {
    data object Checking : RootStatus()
    data class Granted(
        val suPath: String,
        val environment: RootEnvironment = RootEnvironment()
    ) : RootStatus()
    data class Available(
        val suPath: String,
        val environment: RootEnvironment = RootEnvironment()
    ) : RootStatus()
    data class Denied(
        val suPath: String,
        val environment: RootEnvironment = RootEnvironment()
    ) : RootStatus()
    data class NotFound(
        val environment: RootEnvironment = RootEnvironment()
    ) : RootStatus()

    val isBinaryFound: Boolean
        get() = this is Granted || this is Available || this is Denied

    val suBinaryPath: String?
        get() = when (this) {
            is Granted -> suPath
            is Available -> suPath
            is Denied -> suPath
            Checking, is NotFound -> null
        }

    val rootEnvironment: RootEnvironment
        get() = when (this) {
            is Granted -> environment
            is Available -> environment
            is Denied -> environment
            is NotFound -> environment
            Checking -> RootEnvironment()
        }
}
