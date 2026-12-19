package com.example.scriptmanager

import android.app.Application
import com.example.scriptmanager.data.RootDetector
import com.example.scriptmanager.data.ScriptRepository
import com.example.scriptmanager.data.ScriptRunner
import com.example.scriptmanager.util.ThemePreferences

class ScriptManagerApp : Application() {

    lateinit var rootDetector: RootDetector
        private set

    lateinit var scriptRepository: ScriptRepository
        private set

    lateinit var scriptRunner: ScriptRunner
        private set

    override fun onCreate() {
        super.onCreate()
        ThemePreferences.applySavedTheme(this)

        rootDetector = RootDetector()
        scriptRepository = ScriptRepository(this)
        scriptRunner = ScriptRunner { scriptId, exitCode, wasStopped ->
            scriptRepository.recordExecutionResult(
                scriptId = scriptId,
                exitCode = exitCode,
                wasStopped = wasStopped
            )
        }
    }
}
