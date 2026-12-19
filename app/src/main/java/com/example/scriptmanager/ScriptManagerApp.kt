package com.example.scriptmanager

import android.app.Application
import com.example.scriptmanager.data.ExecutionHistoryRepository
import com.example.scriptmanager.data.RootCommandManager
import com.example.scriptmanager.data.RootDetector
import com.example.scriptmanager.data.ScriptRepository
import com.example.scriptmanager.data.ScriptRunner
import com.example.scriptmanager.util.ThemePreferences

class ScriptManagerApp : Application() {

    lateinit var rootDetector: RootDetector
        private set

    lateinit var rootCommandManager: RootCommandManager
        private set

    lateinit var scriptRepository: ScriptRepository
        private set

    lateinit var historyRepository: ExecutionHistoryRepository
        private set

    lateinit var scriptRunner: ScriptRunner
        private set

    override fun onCreate() {
        super.onCreate()
        ThemePreferences.applySavedTheme(this)

        rootDetector = RootDetector()
        rootCommandManager = RootCommandManager(rootDetector)
        scriptRepository = ScriptRepository(this)
        historyRepository = ExecutionHistoryRepository(this)
        scriptRunner = ScriptRunner { record ->
            historyRepository.addRecord(record)
            scriptRepository.recordExecutionResult(
                scriptId = record.scriptId,
                exitCode = record.exitCode,
                wasStopped = record.wasStopped || record.timedOut,
                runAtMillis = record.startedAtMillis
            )
        }
    }
}
