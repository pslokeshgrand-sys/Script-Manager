package com.example.scriptmanager.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.scriptmanager.data.RootDetector
import com.example.scriptmanager.data.ScriptAnalyzer
import com.example.scriptmanager.data.ScriptRepository
import com.example.scriptmanager.data.ScriptRunConfig
import com.example.scriptmanager.data.ScriptRunner
import com.example.scriptmanager.data.model.ExecutionSnapshot
import com.example.scriptmanager.data.model.RiskReport
import com.example.scriptmanager.data.model.RootStatus
import com.example.scriptmanager.data.model.ScriptItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ScriptDetailViewModel(
    private val scriptId: String,
    private val repository: ScriptRepository,
    private val rootDetector: RootDetector,
    private val runner: ScriptRunner
) : ViewModel() {

    val script: StateFlow<ScriptItem?> = repository.scripts
        .map { list -> list.firstOrNull { it.id == scriptId } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = repository.getScriptById(scriptId)
        )

    private val _content = MutableStateFlow("")
    val content: StateFlow<String> = _content.asStateFlow()

    private val _contentError = MutableStateFlow<String?>(null)
    val contentError: StateFlow<String?> = _contentError.asStateFlow()

    private val _riskReport = MutableStateFlow(RiskReport())
    val riskReport: StateFlow<RiskReport> = _riskReport.asStateFlow()

    private val _rootStatus = MutableStateFlow<RootStatus>(RootStatus.Checking)
    val rootStatus: StateFlow<RootStatus> = _rootStatus.asStateFlow()

    val execution: StateFlow<ExecutionSnapshot> = runner.state

    init {
        reloadContent()
        checkRoot()
    }

    fun reloadContent() {
        val item = repository.getScriptById(scriptId)
        if (item == null) {
            _contentError.value = "Script file not found"
            return
        }
        viewModelScope.launch {
            repository.readScriptContent(item)
                .onSuccess { text ->
                    _content.value = text
                    _contentError.value = null
                    _riskReport.value = ScriptAnalyzer.analyze(text)
                }
                .onFailure {
                    _contentError.value = it.message ?: "Unable to read script"
                }
        }
    }

    private fun checkRoot() {
        viewModelScope.launch {
            _rootStatus.value = rootDetector.detectPassive()
        }
    }

    fun setTrusted(trusted: Boolean) {
        viewModelScope.launch {
            repository.setTrusted(scriptId, trusted)
        }
    }

    fun setUseRoot(useRoot: Boolean) {
        viewModelScope.launch {
            repository.setUseRoot(scriptId, useRoot)
        }
    }

    fun togglePin() {
        val current = repository.getScriptById(scriptId) ?: return
        viewModelScope.launch {
            repository.setPinned(scriptId, !current.isPinned)
        }
    }

    fun acceptNewHash() {
        viewModelScope.launch {
            repository.acceptIntegrityHash(scriptId)
            reloadContent()
        }
    }

    fun updateExecutionOptions(
        mountMaster: Boolean,
        defaultArgs: String,
        envVars: String,
        workingDir: String,
        timeoutSeconds: Int
    ) {
        viewModelScope.launch {
            repository.updateExecutionOptions(
                scriptId = scriptId,
                mountMaster = mountMaster,
                defaultArgs = defaultArgs,
                envVars = envVars,
                workingDir = workingDir,
                timeoutSeconds = timeoutSeconds
            )
        }
    }

    suspend fun runScript(): RunLaunchResult {
        val item = repository.getScriptById(scriptId) ?: return RunLaunchResult.MissingScript
        if (!repository.verifyIntegrityBeforeRun(scriptId)) {
            reloadContent()
            return RunLaunchResult.IntegrityMismatch
        }
        if (!item.isTrusted) return RunLaunchResult.Untrusted
        if (runner.state.value.isRunning) return RunLaunchResult.AnotherRunning

        val suPath = if (item.useRoot) _rootStatus.value.suBinaryPath else null
        val config = ScriptRunConfig(
            argsRaw = item.defaultArgs,
            envVarsRaw = item.envVars,
            workingDir = item.workingDir,
            mountMaster = item.mountMaster,
            timeoutSeconds = item.timeoutSeconds
        )
        val started = runner.start(
            scriptId = item.id,
            scriptFile = repository.getScriptFile(item),
            scriptName = item.displayName,
            asRoot = item.useRoot,
            suPath = suPath,
            config = config
        )
        return if (started) RunLaunchResult.Started else RunLaunchResult.MissingScript
    }

    fun sendStdin(line: String): Boolean {
        if (!runner.state.value.isRunningScript(scriptId)) return false
        return runner.sendInput(line)
    }

    fun stopScript() {
        if (runner.state.value.isRunningScript(scriptId)) {
            runner.stop()
        }
    }

    fun clearLogs() {
        runner.clearLogs(scriptId)
    }

    suspend fun deleteCurrentScript(): Boolean {
        if (runner.state.value.isRunningScript(scriptId)) {
            runner.stop()
        }
        return repository.deleteScript(scriptId)
    }

    enum class RunLaunchResult {
        Started,
        Untrusted,
        MissingScript,
        AnotherRunning,
        IntegrityMismatch
    }

    class Factory(
        private val scriptId: String,
        private val repository: ScriptRepository,
        private val rootDetector: RootDetector,
        private val runner: ScriptRunner
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ScriptDetailViewModel(scriptId, repository, rootDetector, runner) as T
        }
    }
}
