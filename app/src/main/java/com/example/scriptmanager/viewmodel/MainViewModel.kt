package com.example.scriptmanager.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.scriptmanager.data.RootDetector
import com.example.scriptmanager.data.ScriptRepository
import com.example.scriptmanager.data.ScriptRunner
import com.example.scriptmanager.data.model.ExecutionPhase
import com.example.scriptmanager.data.model.RootStatus
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.ui.state.MainUiState
import com.example.scriptmanager.ui.state.ScriptFilter
import com.example.scriptmanager.ui.state.ScriptSort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(
    private val repository: ScriptRepository,
    private val rootDetector: RootDetector,
    private val runner: ScriptRunner
) : ViewModel() {

    private val _rootStatus = MutableStateFlow<RootStatus>(RootStatus.Checking)
    private val _query = MutableStateFlow("")
    private val _filter = MutableStateFlow(ScriptFilter.ALL)
    private val _sort = MutableStateFlow(ScriptSort.RECENT)

    private val _combinedFilters = combine(_query, _filter, _sort) { query, filter, sort ->
        Triple(query, filter, sort)
    }

    val uiState: StateFlow<MainUiState> = combine(
        _rootStatus,
        repository.scripts,
        _combinedFilters,
        runner.state
    ) { rootStatus, scripts, (query, filter, sort), execState ->
        val runningId = (execState.phase as? ExecutionPhase.Running)?.scriptId
        val visible = filterAndSortScripts(scripts, query, filter, sort)
        MainUiState(
            rootStatus = rootStatus,
            allScripts = scripts,
            visibleScripts = visible,
            query = query,
            filter = filter,
            sort = sort,
            runningScriptId = runningId
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState()
    )

    init {
        checkRootPassive()
    }

    fun checkRootPassive() {
        viewModelScope.launch {
            _rootStatus.value = RootStatus.Checking
            _rootStatus.value = rootDetector.detectPassive()
        }
    }

    fun verifyRootAccess() {
        viewModelScope.launch {
            _rootStatus.value = RootStatus.Checking
            _rootStatus.value = rootDetector.verifyRootAccess()
        }
    }

    fun setQuery(query: String) {
        _query.value = query
    }

    fun setFilter(filter: ScriptFilter) {
        _filter.value = filter
    }

    fun setSort(sort: ScriptSort) {
        _sort.value = sort
    }

    suspend fun importScript(uri: Uri): Result<ScriptItem> {
        return repository.importFromUri(uri)
    }

    suspend fun exportBackupJson(): String {
        return repository.exportBackupJson()
    }

    suspend fun importBackupJson(json: String): Result<Int> {
        return repository.importBackupJson(json)
    }

    fun toggleTrust(item: ScriptItem) {
        viewModelScope.launch {
            repository.setTrusted(item.id, !item.isTrusted)
        }
    }

    fun togglePin(item: ScriptItem) {
        viewModelScope.launch {
            repository.setPinned(item.id, !item.isPinned)
        }
    }

    fun deleteScript(item: ScriptItem) {
        viewModelScope.launch {
            if (runner.state.value.isRunningScript(item.id)) {
                runner.stop()
            }
            repository.deleteScript(item.id)
        }
    }

    companion object {
        fun filterScripts(
            scripts: List<ScriptItem>,
            query: String,
            filter: ScriptFilter
        ): List<ScriptItem> = filterAndSortScripts(scripts, query, filter, ScriptSort.RECENT)

        fun filterAndSortScripts(
            scripts: List<ScriptItem>,
            query: String,
            filter: ScriptFilter,
            sort: ScriptSort
        ): List<ScriptItem> {
            val normalizedQuery = query.trim().lowercase()
            val filtered = scripts.filter { item ->
                val matchesFilter = when (filter) {
                    ScriptFilter.ALL -> true
                    ScriptFilter.PINNED -> item.isPinned
                    ScriptFilter.TRUSTED -> item.isTrusted
                    ScriptFilter.ROOT -> item.useRoot
                    ScriptFilter.UNTRUSTED -> !item.isTrusted
                }
                val matchesQuery = normalizedQuery.isEmpty() ||
                    item.displayName.lowercase().contains(normalizedQuery) ||
                    item.category.lowercase().contains(normalizedQuery) ||
                    item.description.lowercase().contains(normalizedQuery)
                matchesFilter && matchesQuery
            }

            val comparator = when (sort) {
                ScriptSort.RECENT -> compareByDescending<ScriptItem> { it.isPinned }
                    .thenByDescending { it.importedAtMillis }
                ScriptSort.NAME -> compareByDescending<ScriptItem> { it.isPinned }
                    .thenBy { it.displayName.lowercase() }
                ScriptSort.LAST_RUN -> compareByDescending<ScriptItem> { it.isPinned }
                    .thenByDescending { it.lastRunAtMillis ?: -1L }
                ScriptSort.RISK -> compareByDescending<ScriptItem> { it.isPinned }
                    .thenByDescending { it.riskLevel.ordinal }
                    .thenBy { it.displayName.lowercase() }
            }
            return filtered.sortedWith(comparator)
        }
    }

    class Factory(
        private val repository: ScriptRepository,
        private val rootDetector: RootDetector,
        private val runner: ScriptRunner
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(repository, rootDetector, runner) as T
        }
    }
}
