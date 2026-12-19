package com.example.scriptmanager.data.model

data class FilePermissionInfo(
    val path: String,
    val exists: Boolean,
    val octalMode: String = "",
    val symbolicMode: String = "",
    val owner: String = "",
    val group: String = "",
    val sizeBytes: Long = 0L
) {
    val ownerGroup: String
        get() = when {
            owner.isNotBlank() && group.isNotBlank() -> "$owner:$group"
            owner.isNotBlank() -> owner
            else -> "unknown"
        }

    val displayPermission: String
        get() = when {
            octalMode.isNotBlank() && symbolicMode.isNotBlank() -> "$octalMode ($symbolicMode)"
            octalMode.isNotBlank() -> octalMode
            symbolicMode.isNotBlank() -> symbolicMode
            else -> "unknown"
        }
}
