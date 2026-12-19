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
    val wasStopped: Boolean = false,
    val description: String = "",
    val category: String = DEFAULT_CATEGORY,
    val isPinned: Boolean = false,
    val sha256: String = "",
    val mountMaster: Boolean = false,
    val defaultArgs: String = "",
    val envVars: String = "",
    val workingDir: String = "",
    val timeoutSeconds: Int = 0,
    val riskLevel: RiskLevel = RiskLevel.LOW,
    val runCount: Int = 0,
    val integrityMismatch: Boolean = false,
    val permissionMode: String = "700",
    val deployedPath: String? = null
) {
    companion object {
        const val DEFAULT_CATEGORY = "General"
        val PRESET_CATEGORIES = listOf(
            "General",
            "System",
            "Magisk",
            "Performance",
            "Backup",
            "Network",
            "Cleanup"
        )
    }
}
