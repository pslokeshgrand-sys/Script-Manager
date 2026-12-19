package com.example.scriptmanager.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.scriptmanager.R
import com.example.scriptmanager.ScriptManagerApp
import com.example.scriptmanager.data.model.ExecutionPhase
import com.example.scriptmanager.data.model.ExecutionSnapshot
import com.example.scriptmanager.data.model.LogEntry
import com.example.scriptmanager.data.model.LogStream
import com.example.scriptmanager.data.model.RootStatus
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.databinding.ActivityScriptDetailBinding
import com.example.scriptmanager.util.Formatters
import com.example.scriptmanager.viewmodel.ScriptDetailViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class ScriptDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityScriptDetailBinding

    private val scriptId: String by lazy {
        intent.getStringExtra(EXTRA_SCRIPT_ID).orEmpty()
    }

    private val viewModel: ScriptDetailViewModel by viewModels {
        val app = application as ScriptManagerApp
        ScriptDetailViewModel.Factory(
            scriptId = scriptId,
            repository = app.scriptRepository,
            rootDetector = app.rootDetector,
            runner = app.scriptRunner
        )
    }

    private var lastLogCount = 0
    private var isUpdatingSwitches = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityScriptDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (scriptId.isBlank()) {
            finish()
            return
        }

        applyWindowInsets()
        setupToolbar()
        setupControls()
        observeState()
    }

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.detailCoordinator) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBarLayout.updatePadding(top = bars.top)
            binding.scrollView.updatePadding(
                left = bars.left,
                right = bars.right,
                bottom = bars.bottom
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
                R.id.action_theme -> {
                    ThemeDialogHelper.show(this)
                    true
                }
                R.id.action_delete -> {
                    viewModel.script.value?.let { confirmDelete(it) }
                    true
                }
                else -> false
            }
        }
    }

    private fun setupControls() {
        binding.switchTrusted.setOnCheckedChangeListener { _, isChecked ->
            if (!isUpdatingSwitches) {
                viewModel.setTrusted(isChecked)
            }
        }

        binding.switchRoot.setOnCheckedChangeListener { _, isChecked ->
            if (!isUpdatingSwitches) {
                viewModel.setUseRoot(isChecked)
            }
        }

        binding.btnRun.setOnClickListener {
            val currentScript = viewModel.script.value ?: return@setOnClickListener
            if (!currentScript.isTrusted) {
                showUntrustedDialog(currentScript)
            } else {
                showConfirmRunDialog(currentScript)
            }
        }

        binding.btnStop.setOnClickListener {
            viewModel.stopScript()
            Snackbar.make(binding.detailCoordinator, R.string.msg_stop_requested, Snackbar.LENGTH_SHORT).show()
        }

        binding.btnCopyScript.setOnClickListener {
            copyToClipboard("Script", viewModel.content.value)
        }

        binding.btnCopyLogs.setOnClickListener {
            val logText = buildPlainLogs(viewModel.execution.value)
            copyToClipboard("Script Logs", logText)
        }

        binding.btnClearLogs.setOnClickListener {
            viewModel.clearLogs()
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.script.collect { item ->
                        if (item != null) {
                            renderScript(item)
                        }
                    }
                }
                launch {
                    viewModel.content.collect { content ->
                        if (content.isNotEmpty()) {
                            binding.tvScriptContent.text = Formatters.formatWithLineNumbers(content)
                        }
                    }
                }
                launch {
                    viewModel.contentError.collect { error ->
                        if (error != null) {
                            binding.tvScriptContent.text = error
                        }
                    }
                }
                launch {
                    viewModel.rootStatus.collect { status ->
                        renderRootCapability(status)
                    }
                }
                launch {
                    viewModel.execution.collect { snapshot ->
                        renderExecution(snapshot)
                    }
                }
            }
        }
    }

    private fun renderScript(item: ScriptItem) {
        binding.toolbar.title = item.displayName
        val sizeText = Formatters.formatFileSize(item.sizeBytes)
        val linesText = getString(R.string.detail_lines_format, item.lineCount)
        val lastRunText = item.lastRunAtMillis?.let {
            getString(R.string.detail_last_run, Formatters.formatRelativeTime(it))
        } ?: getString(R.string.detail_never_run)

        binding.tvDetailMeta.text = "$sizeText • $linesText • $lastRunText"
        binding.tvLineCount.text = linesText

        isUpdatingSwitches = true
        if (binding.switchTrusted.isChecked != item.isTrusted) {
            binding.switchTrusted.isChecked = item.isTrusted
        }
        if (binding.switchRoot.isChecked != item.useRoot) {
            binding.switchRoot.isChecked = item.useRoot
        }
        isUpdatingSwitches = false
    }

    private fun renderRootCapability(status: RootStatus) {
        val available = status.isBinaryFound
        binding.switchRoot.isEnabled = available || binding.switchRoot.isChecked
        binding.tvRootSwitchSubtitle.text = if (available) {
            getString(R.string.detail_root_subtitle)
        } else {
            getString(R.string.detail_root_unavailable)
        }
    }

    private fun renderExecution(snapshot: ExecutionSnapshot) {
        val isThisRunning = snapshot.isRunningScript(scriptId)
        binding.btnRun.isEnabled = !snapshot.isRunning
        binding.btnStop.isEnabled = isThisRunning
        binding.switchTrusted.isEnabled = !isThisRunning
        binding.switchRoot.isEnabled = !isThisRunning && (
            viewModel.rootStatus.value.isBinaryFound || binding.switchRoot.isChecked
            )
        binding.progressRunning.visibility = if (isThisRunning) View.VISIBLE else View.GONE

        if (snapshot.scriptId == scriptId) {
            when (val phase = snapshot.phase) {
                ExecutionPhase.Idle -> setStatusChip(
                    text = getString(R.string.label_idle),
                    bgRes = R.color.md_theme_secondaryContainer,
                    textColorRes = R.color.md_theme_onSecondaryContainer
                )
                is ExecutionPhase.Running -> setStatusChip(
                    text = getString(R.string.label_running),
                    bgRes = R.color.status_info_container,
                    textColorRes = R.color.status_info
                )
                is ExecutionPhase.Finished -> when {
                    phase.wasStopped -> setStatusChip(
                        text = getString(R.string.label_stopped),
                        bgRes = R.color.status_warning_container,
                        textColorRes = R.color.status_warning
                    )
                    phase.exitCode == 0 -> setStatusChip(
                        text = getString(R.string.label_success, phase.exitCode),
                        bgRes = R.color.status_success_container,
                        textColorRes = R.color.status_success
                    )
                    else -> setStatusChip(
                        text = getString(R.string.label_failed, phase.exitCode),
                        bgRes = R.color.md_theme_errorContainer,
                        textColorRes = R.color.md_theme_error
                    )
                }
            }

            if (snapshot.logs.isEmpty()) {
                binding.tvLogs.text = getString(R.string.detail_log_empty)
                lastLogCount = 0
            } else {
                binding.tvLogs.text = formatColoredLogs(snapshot.logs)
                if (snapshot.logs.size > lastLogCount && isThisRunning) {
                    binding.scrollView.post {
                        binding.scrollView.fullScroll(View.FOCUS_DOWN)
                    }
                }
                lastLogCount = snapshot.logs.size
            }
        }
    }

    private fun setStatusChip(text: String, bgRes: Int, textColorRes: Int) {
        binding.chipExecutionStatus.text = text
        binding.chipExecutionStatus.setChipBackgroundColorResource(bgRes)
        binding.chipExecutionStatus.setTextColor(ContextCompat.getColor(this, textColorRes))
    }

    private fun formatColoredLogs(entries: List<LogEntry>): CharSequence {
        val stdoutColor = ContextCompat.getColor(this, R.color.console_stdout)
        val stderrColor = ContextCompat.getColor(this, R.color.console_stderr)
        val systemColor = ContextCompat.getColor(this, R.color.console_system)

        return SpannableStringBuilder().apply {
            entries.forEachIndexed { index, entry ->
                val (prefix, color) = when (entry.stream) {
                    LogStream.STDOUT -> "" to stdoutColor
                    LogStream.STDERR -> "[ERR] " to stderrColor
                    LogStream.SYSTEM -> "[SYS] " to systemColor
                }
                val start = length
                append(prefix)
                append(entry.text)
                if (index < entries.lastIndex) append('\n')
                setSpan(
                    ForegroundColorSpan(color),
                    start,
                    length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
    }

    private fun buildPlainLogs(snapshot: ExecutionSnapshot): String {
        if (snapshot.scriptId != scriptId || snapshot.logs.isEmpty()) return ""
        return snapshot.logs.joinToString("\n") { entry ->
            when (entry.stream) {
                LogStream.STDOUT -> entry.text
                LogStream.STDERR -> "[ERR] ${entry.text}"
                LogStream.SYSTEM -> "[SYS] ${entry.text}"
            }
        }
    }

    private fun showUntrustedDialog(item: ScriptItem) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.confirm_untrusted_title)
            .setMessage(getString(R.string.confirm_untrusted_message, item.displayName))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_trust_and_review) { _, _ ->
                viewModel.setTrusted(true)
            }
            .show()
    }

    private fun showConfirmRunDialog(item: ScriptItem) {
        val messageRes = if (item.useRoot) {
            R.string.confirm_run_message_root
        } else {
            R.string.confirm_run_message_shell
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.confirm_run_title)
            .setMessage(getString(messageRes, item.displayName))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_run_now) { _, _ ->
                when (viewModel.runScript()) {
                    ScriptDetailViewModel.RunLaunchResult.Started -> Unit
                    ScriptDetailViewModel.RunLaunchResult.Untrusted -> showUntrustedDialog(item)
                    ScriptDetailViewModel.RunLaunchResult.MissingScript ->
                        Snackbar.make(binding.detailCoordinator, R.string.msg_script_missing, Snackbar.LENGTH_LONG).show()
                    ScriptDetailViewModel.RunLaunchResult.AnotherRunning ->
                        Snackbar.make(binding.detailCoordinator, R.string.msg_another_running, Snackbar.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun confirmDelete(item: ScriptItem) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_dialog_title)
            .setMessage(getString(R.string.delete_dialog_message, item.displayName))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                lifecycleScope.launch {
                    viewModel.deleteCurrentScript()
                    finish()
                }
            }
            .show()
    }

    private fun copyToClipboard(label: String, text: String) {
        if (text.isEmpty()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Snackbar.make(binding.detailCoordinator, R.string.msg_copied, Snackbar.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_SCRIPT_ID = "extra_script_id"
    }
}
