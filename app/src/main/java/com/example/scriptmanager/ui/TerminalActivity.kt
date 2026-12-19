package com.example.scriptmanager.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.scriptmanager.R
import com.example.scriptmanager.ScriptManagerApp
import com.example.scriptmanager.data.model.LogEntry
import com.example.scriptmanager.data.model.LogStream
import com.example.scriptmanager.databinding.ActivityTerminalBinding
import com.example.scriptmanager.util.AppPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

class TerminalActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTerminalBinding
    private val app by lazy { application as ScriptManagerApp }

    private val entries = mutableListOf<LogEntry>()
    private var rootMode = false
    private var suPath: String? = null

    @Volatile
    private var activeProcess: Process? = null
    private val stopRequested = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityTerminalBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyWindowInsets()
        setupToolbar()
        setupControls()
        detectRoot()
        appendLine(LogStream.SYSTEM, getString(R.string.terminal_welcome))
    }

    override fun onDestroy() {
        stopActiveProcess()
        super.onDestroy()
    }

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.terminalCoordinator) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            binding.appBarLayout.updatePadding(top = bars.top)
            binding.terminalContent.updatePadding(
                left = bars.left,
                right = bars.right,
                bottom = maxOf(bars.bottom, ime.bottom)
            )
            insets
        }
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_history -> {
                    showCommandHistoryDialog()
                    true
                }
                R.id.action_copy -> {
                    copyOutput()
                    true
                }
                R.id.action_clear -> {
                    entries.clear()
                    renderOutput()
                    true
                }
                R.id.action_share -> {
                    shareOutput()
                    true
                }
                R.id.action_clear_history -> {
                    AppPreferences.clearTerminalHistory(this)
                    Snackbar.make(binding.terminalCoordinator, R.string.msg_cmd_history_cleared, Snackbar.LENGTH_SHORT).show()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupControls() {
        binding.chipGroupShellMode.setOnCheckedStateChangeListener { _, checkedIds ->
            val wantsRoot = checkedIds.firstOrNull() == R.id.chipModeRoot
            if (wantsRoot && suPath == null) {
                binding.chipModeShell.isChecked = true
                Snackbar.make(binding.terminalCoordinator, R.string.msg_root_unavailable_terminal, Snackbar.LENGTH_LONG).show()
                return@setOnCheckedStateChangeListener
            }
            rootMode = wantsRoot
            updatePromptUi()
        }

        binding.btnRunCmd.setOnClickListener { submitCommand() }
        binding.etCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitCommand()
                true
            } else {
                false
            }
        }

        binding.btnStopCmd.setOnClickListener {
            stopActiveProcess()
        }
    }

    private fun detectRoot() {
        lifecycleScope.launch {
            suPath = withContext(Dispatchers.IO) { app.rootDetector.findSuBinary() }
            if (suPath == null) {
                binding.chipModeRoot.isEnabled = false
            }
            updatePromptUi()
        }
    }

    private fun updatePromptUi() {
        binding.tilCommand.prefixText = if (rootMode) "# " else "$ "
        binding.tvTerminalStatus.text = if (rootMode) {
            getString(R.string.terminal_status_root, suPath ?: "su")
        } else {
            getString(R.string.terminal_status_shell)
        }
    }

    private fun submitCommand() {
        val cmd = binding.etCommand.text?.toString()?.trim().orEmpty()
        if (cmd.isEmpty()) return
        if (activeProcess != null) {
            Snackbar.make(binding.terminalCoordinator, R.string.msg_another_running, Snackbar.LENGTH_SHORT).show()
            return
        }

        AppPreferences.addTerminalHistory(this, cmd)
        binding.etCommand.text?.clear()

        if (cmd == "clear") {
            entries.clear()
            renderOutput()
            return
        }

        val prompt = if (rootMode) "#" else "$"
        appendLine(LogStream.STDIN, "$prompt $cmd")
        runShellCommand(cmd, rootMode)
    }

    private fun runShellCommand(command: String, asRoot: Boolean) {
        stopRequested.set(false)
        setRunning(true)
        val startTime = System.currentTimeMillis()

        lifecycleScope.launch(Dispatchers.IO) {
            var exitCode = -1
            try {
                val cmdList = if (asRoot) {
                    val resolvedSu = suPath ?: throw IllegalStateException("Root binary (su) not found")
                    listOf(resolvedSu, "-c", command)
                } else {
                    listOf("/system/bin/sh", "-c", command)
                }

                val process = ProcessBuilder(cmdList).start()
                activeProcess = process

                val outJob = launch { streamToConsole(process.inputStream, LogStream.STDOUT) }
                val errJob = launch { streamToConsole(process.errorStream, LogStream.STDERR) }
                exitCode = process.waitFor()
                joinAll(outJob, errJob)
            } catch (e: Exception) {
                if (!stopRequested.get()) {
                    withContext(Dispatchers.Main) {
                        appendLine(LogStream.STDERR, e.message ?: "Command failed")
                    }
                }
            } finally {
                activeProcess = null
                val elapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(0L)
                val stopped = stopRequested.get()
                withContext(Dispatchers.Main) {
                    val msg = if (stopped) {
                        "Stopped by user (${elapsed} ms)."
                    } else {
                        "Exit code $exitCode (${elapsed} ms)."
                    }
                    appendLine(LogStream.SYSTEM, msg)
                    setRunning(false)
                }
            }
        }
    }

    private suspend fun streamToConsole(stream: InputStream, logStream: LogStream) {
        try {
            stream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    withContext(Dispatchers.Main) {
                        appendLine(logStream, line)
                    }
                }
            }
        } catch (_: Exception) {
            // Stream closed when process exits or is stopped.
        }
    }

    private fun stopActiveProcess() {
        val process = activeProcess ?: return
        if (!stopRequested.compareAndSet(false, true)) return
        appendLine(LogStream.SYSTEM, "Stopping command…")
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                process.destroy()
                delay(500L)
                if (activeProcess === process) {
                    process.destroyForcibly()
                }
            } catch (_: Exception) {
                // Ignore.
            }
        }
    }

    private fun setRunning(running: Boolean) {
        binding.btnStopCmd.isEnabled = running
        binding.btnRunCmd.isEnabled = !running
        binding.chipModeShell.isEnabled = !running
        binding.chipModeRoot.isEnabled = !running && suPath != null
        binding.progressTerminal.visibility = if (running) View.VISIBLE else View.GONE
    }

    private fun appendLine(stream: LogStream, text: String) {
        if (entries.size >= MAX_LINES) {
            entries.removeAt(0)
        }
        entries.add(LogEntry(stream, text))
        renderOutput()
    }

    private fun renderOutput() {
        val stdoutColor = ContextCompat.getColor(this, R.color.console_stdout)
        val stderrColor = ContextCompat.getColor(this, R.color.console_stderr)
        val systemColor = ContextCompat.getColor(this, R.color.console_system)
        val cmdColor = ContextCompat.getColor(this, R.color.console_stdin)

        val builder = SpannableStringBuilder()
        entries.forEachIndexed { idx, entry ->
            val (prefix, color) = when (entry.stream) {
                LogStream.STDOUT -> "" to stdoutColor
                LogStream.STDERR -> "[ERR] " to stderrColor
                LogStream.SYSTEM -> "[SYS] " to systemColor
                LogStream.STDIN -> "" to cmdColor
            }
            val start = builder.length
            builder.append(prefix)
            builder.append(entry.text)
            if (idx < entries.lastIndex) builder.append('\n')
            builder.setSpan(
                ForegroundColorSpan(color),
                start,
                builder.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        binding.tvTerminalOutput.text = builder
        binding.terminalScrollView.post {
            binding.terminalScrollView.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun showCommandHistoryDialog() {
        val history = AppPreferences.getTerminalHistory(this)
        if (history.isEmpty()) {
            Snackbar.make(binding.terminalCoordinator, R.string.msg_cmd_history_empty, Snackbar.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.action_cmd_history)
            .setItems(history.toTypedArray()) { _, which ->
                binding.etCommand.setText(history[which])
                binding.etCommand.setSelection(history[which].length)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun buildPlainText(): String = entries.joinToString("\n") { e ->
        when (e.stream) {
            LogStream.STDERR -> "[ERR] ${e.text}"
            LogStream.SYSTEM -> "[SYS] ${e.text}"
            else -> e.text
        }
    }

    private fun copyOutput() {
        val text = buildPlainText()
        if (text.isBlank()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Terminal Output", text))
        Snackbar.make(binding.terminalCoordinator, R.string.msg_copied, Snackbar.LENGTH_SHORT).show()
    }

    private fun shareOutput() {
        val text = buildPlainText()
        if (text.isBlank()) {
            Snackbar.make(binding.terminalCoordinator, R.string.msg_no_logs_to_share, Snackbar.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Terminal Output")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.action_share)))
    }

    companion object {
        private const val MAX_LINES = 1000
    }
}
