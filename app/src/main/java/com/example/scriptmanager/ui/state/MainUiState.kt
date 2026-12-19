package com.example.scriptmanager.ui.state

import com.example.scriptmanager.data.model.RootStatus
import com.example.scriptmanager.data.model.ScriptItem

enum class ScriptFilter {
    ALL,
    PINNED,
    TRUSTED,
    ROOT,
    UNTRUSTED
}

enum class ScriptSort {
    RECENT,
    NAME,
    LAST_RUN,
    RISK
}

data class MainUiState(
    val rootStatus: RootStatus = RootStatus.Checking,
    val allScripts: List<ScriptItem> = emptyList(),
    val visibleScripts: List<ScriptItem> = emptyList(),
    val query: String = "",
    val filter: ScriptFilter = ScriptFilter.ALL,
    val sort: ScriptSort = ScriptSort.RECENT,
    val runningScriptId: String? = null
) {
    val isFiltered: Boolean
        get() = query.isNotBlank() || filter != ScriptFilter.ALL
}
