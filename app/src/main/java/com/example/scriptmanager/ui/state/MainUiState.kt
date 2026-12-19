package com.example.scriptmanager.ui.state

import com.example.scriptmanager.data.model.RootStatus
import com.example.scriptmanager.data.model.ScriptItem

enum class ScriptFilter {
    ALL,
    TRUSTED,
    UNTRUSTED
}

data class MainUiState(
    val rootStatus: RootStatus = RootStatus.Checking,
    val allScripts: List<ScriptItem> = emptyList(),
    val visibleScripts: List<ScriptItem> = emptyList(),
    val query: String = "",
    val filter: ScriptFilter = ScriptFilter.ALL,
    val runningScriptId: String? = null
) {
    val isFiltered: Boolean
        get() = query.isNotBlank() || filter != ScriptFilter.ALL
}
