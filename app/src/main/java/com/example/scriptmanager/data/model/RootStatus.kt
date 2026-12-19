package com.example.scriptmanager.data.model

sealed class RootStatus {
    data object Checking : RootStatus()
    data class Granted(val suPath: String) : RootStatus()
    data class Available(val suPath: String) : RootStatus()
    data class Denied(val suPath: String) : RootStatus()
    data object NotFound : RootStatus()

    val isBinaryFound: Boolean
        get() = this is Granted || this is Available || this is Denied

    val suBinaryPath: String?
        get() = when (this) {
            is Granted -> suPath
            is Available -> suPath
            is Denied -> suPath
            Checking, NotFound -> null
        }
}
