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

    val uiState: StateFlow<MainUiState> = combine(
        _rootStatus,
        repository.scripts,
        _query,
        _filter,
        runner.state
    ) { rootStatus, scripts, query, filter, execState ->
        val runningId = (execState.phase as? ExecutionPhase.Running)?.scriptId
        val visible = filterScripts(scripts, query, filter)
        MainUiState(
            rootStatus = rootStatus,
            allScripts = scripts,
            visibleScripts = visible,
            query = query,
            filter = filter,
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

    suspend fun importScript(uri: Uri): Result<ScriptItem> {
        return repository.importFromUri(uri)
    }

    fun toggleTrust(item: ScriptItem) {
        viewModelScope.launch {
            repository.setTrusted(item.id, !item.isTrusted)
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
        ): List<ScriptItem> {
            val normalizedQuery = query.trim().lowercase()
            return scripts.filter { item ->
                val matchesFilter = when (filter) {
                    ScriptFilter.ALL -> true
                    ScriptFilter.TRUSTED -> item.isTrusted
                    ScriptFilter.UNTRUSTED -> !item.isTrusted
                }
                val matchesQuery = normalizedQuery.isEmpty() ||
                    item.displayName.lowercase().contains(normalizedQuery)
                matchesFilter && matchesQuery
            }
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
