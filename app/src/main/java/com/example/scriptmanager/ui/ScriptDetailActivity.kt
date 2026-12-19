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
import com.example.scriptmanager.data.ScriptRunner
import com.example.scriptmanager.data.model.ExecutionPhase
import com.example.scriptmanager.data.model.ExecutionSnapshot
import com.example.scriptmanager.data.model.LogEntry
import com.example.scriptmanager.data.model.LogStream
import com.example.scriptmanager.data.model.RiskLevel
import com.example.scriptmanager.data.model.RiskReport
import com.example.scriptmanager.data.model.RootStatus
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.databinding.ActivityScriptDetailBinding
import com.example.scriptmanager.databinding.DialogExecutionOptionsBinding
import com.example.scriptmanager.util.Formatters
import com.example.scriptmanager.util.ShellSyntaxHighlighter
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

    override fun onResume() {
        super.onResume()
        viewModel.reloadContent()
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
                R.id.action_edit -> {
                    openEditor()
                    true
                }
                R.id.action_history -> {
                    val intent = Intent(this, ExecutionHistoryActivity::class.java).apply {
                        putExtra(ExecutionHistoryActivity.EXTRA_SCRIPT_ID, scriptId)
                        putExtra(
                            ExecutionHistoryActivity.EXTRA_SCRIPT_NAME,
                            viewModel.script.value?.displayName.orEmpty()
                        )
                    }
                    startActivity(intent)
                    true
                }
                R.id.action_permissions -> {
                    startActivity(Intent(this, PermissionManagerActivity::class.java))
                    true
                }
                R.id.action_pin -> {
                    viewModel.togglePin()
                    true
                }
                R.id.action_share_logs -> {
                    shareLogs()
                    true
                }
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

        binding.btnAcceptHash.setOnClickListener {
            viewModel.acceptNewHash()
            Snackbar.make(binding.detailCoordinator, R.string.msg_hash_accepted, Snackbar.LENGTH_LONG).show()
        }

        binding.btnRunOptions.setOnClickListener {
            viewModel.script.value?.let { showExecutionOptionsDialog(it) }
        }

        binding.cardRisk.setOnClickListener {
            showRiskFindingsDialog(viewModel.riskReport.value)
        }

        binding.btnRun.setOnClickListener {
            val currentScript = viewModel.script.value ?: return@setOnClickListener
            when {
                currentScript.integrityMismatch -> Snackbar.make(
                    binding.detailCoordinator,
                    R.string.msg_integrity_blocked,
                    Snackbar.LENGTH_LONG
                ).show()
                !currentScript.isTrusted -> showUntrustedDialog(currentScript)
                else -> showConfirmRunDialog(currentScript)
            }
        }

        binding.btnStop.setOnClickListener {
            viewModel.stopScript()
            Snackbar.make(binding.detailCoordinator, R.string.msg_stop_requested, Snackbar.LENGTH_SHORT).show()
        }

        binding.btnEditScript.setOnClickListener { openEditor() }

        binding.btnCopyScript.setOnClickListener {
            copyToClipboard("Script", viewModel.content.value)
        }

        binding.btnCopyLogs.setOnClickListener {
            val logText = buildPlainLogs(viewModel.execution.value)
            copyToClipboard("Script Logs", logText)
        }

        binding.btnShareLogs.setOnClickListener {
            shareLogs()
        }

        binding.btnClearLogs.setOnClickListener {
            viewModel.clearLogs()
        }

        binding.btnSendStdin.setOnClickListener { submitStdin() }
        binding.etStdin.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitStdin()
                true
            } else {
                false
            }
        }
    }

    private fun submitStdin() {
        val text = binding.etStdin.text?.toString().orEmpty()
        if (viewModel.sendStdin(text)) {
            binding.etStdin.text?.clear()
        }
    }

    private fun openEditor() {
        val intent = Intent(this, ScriptEditorActivity::class.java).apply {
            putExtra(ScriptEditorActivity.EXTRA_SCRIPT_ID, scriptId)
        }
        startActivity(intent)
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
                            binding.tvScriptContent.text =
                                ShellSyntaxHighlighter.highlightWithLineNumbers(this@ScriptDetailActivity, content)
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
                    viewModel.riskReport.collect { report ->
                        renderRiskReport(report)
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
        binding.toolbar.menu.findItem(R.id.action_pin)?.title = if (item.isPinned) {
            getString(R.string.action_unpin)
        } else {
            getString(R.string.action_pin)
        }

        val sizeText = Formatters.formatFileSize(item.sizeBytes)
        val linesText = getString(R.string.detail_lines_format, item.lineCount)
        val lastRunText = item.lastRunAtMillis?.let {
            getString(R.string.detail_last_run, Formatters.formatRelativeTime(it))
        } ?: getString(R.string.detail_never_run)

        val permTag = "chmod ${item.permissionMode}" + if (!item.deployedPath.isNullOrBlank()) " • /data/local/tmp" else ""
        binding.tvDetailMeta.text = "${item.category} • $sizeText • $linesText • $permTag • $lastRunText"
        binding.tvLineCount.text = linesText

        if (item.sha256.isNotBlank()) {
            binding.tvSha256.visibility = View.VISIBLE
            binding.tvSha256.text = getString(R.string.detail_sha256_label, Formatters.shortHash(item.sha256))
        } else {
            binding.tvSha256.visibility = View.GONE
        }

        if (item.description.isNotBlank()) {
            binding.tvDetailDescription.visibility = View.VISIBLE
            binding.tvDetailDescription.text = item.description
        } else {
            binding.tvDetailDescription.visibility = View.GONE
        }

        binding.cardIntegrityWarning.visibility = if (item.integrityMismatch) View.VISIBLE else View.GONE

        val optionParts = mutableListOf<String>()
        if (item.defaultArgs.isNotBlank()) optionParts.add("Args: ${item.defaultArgs}")
        val envCount = Formatters.parseEnvVars(item.envVars).size
        if (envCount > 0) optionParts.add("$envCount env var(s)")
        if (item.workingDir.isNotBlank()) optionParts.add("cwd: ${item.workingDir}")
        if (item.timeoutSeconds > 0) optionParts.add("Timeout: ${item.timeoutSeconds}s")
        if (item.mountMaster) optionParts.add("--mount-master")
        binding.tvOptionsSummary.text = if (optionParts.isEmpty()) {
            "Default execution options"
        } else {
            optionParts.joinToString(" • ")
        }

        isUpdatingSwitches = true
        if (binding.switchTrusted.isChecked != item.isTrusted) {
            binding.switchTrusted.isChecked = item.isTrusted
        }
        if (binding.switchRoot.isChecked != item.useRoot) {
            binding.switchRoot.isChecked = item.useRoot
        }
        isUpdatingSwitches = false
    }

    private fun renderRiskReport(report: RiskReport) {
        when (report.level) {
            RiskLevel.HIGH -> {
                binding.chipRiskBadge.text = getString(R.string.label_risk_high)
                binding.chipRiskBadge.setChipBackgroundColorResource(R.color.md_theme_errorContainer)
                binding.chipRiskBadge.setTextColor(ContextCompat.getColor(this, R.color.md_theme_error))
                binding.tvRiskSummary.text = getString(R.string.detail_risk_findings_count, report.findings.size)
            }
            RiskLevel.MEDIUM -> {
                binding.chipRiskBadge.text = getString(R.string.label_risk_medium)
                binding.chipRiskBadge.setChipBackgroundColorResource(R.color.status_warning_container)
                binding.chipRiskBadge.setTextColor(ContextCompat.getColor(this, R.color.status_warning))
                binding.tvRiskSummary.text = getString(R.string.detail_risk_findings_count, report.findings.size)
            }
            RiskLevel.LOW -> {
                binding.chipRiskBadge.text = getString(R.string.label_risk_low)
                binding.chipRiskBadge.setChipBackgroundColorResource(R.color.status_success_container)
                binding.chipRiskBadge.setTextColor(ContextCompat.getColor(this, R.color.status_success))
                binding.tvRiskSummary.text = getString(R.string.detail_risk_clean)
            }
        }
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
        binding.btnRunOptions.isEnabled = !isThisRunning
        binding.switchTrusted.isEnabled = !isThisRunning
        binding.switchRoot.isEnabled = !isThisRunning && (
            viewModel.rootStatus.value.isBinaryFound || binding.switchRoot.isChecked
            )
        binding.progressRunning.visibility = if (isThisRunning) View.VISIBLE else View.GONE
        binding.stdinBar.visibility = if (isThisRunning) View.VISIBLE else View.GONE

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
                    phase.timedOut -> setStatusChip(
                        text = getString(R.string.label_timed_out),
                        bgRes = R.color.status_warning_container,
                        textColorRes = R.color.status_warning
                    )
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
        val stdinColor = ContextCompat.getColor(this, R.color.console_stdin)

        return SpannableStringBuilder().apply {
            entries.forEachIndexed { index, entry ->
                val (prefix, color) = when (entry.stream) {
                    LogStream.STDOUT -> "" to stdoutColor
                    LogStream.STDERR -> "[ERR] " to stderrColor
                    LogStream.SYSTEM -> "[SYS] " to systemColor
                    LogStream.STDIN -> "[IN]  " to stdinColor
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
        return ScriptRunner.formatPlainLogs(snapshot.logs)
    }

    private fun showExecutionOptionsDialog(item: ScriptItem) {
        val dialogBinding = DialogExecutionOptionsBinding.inflate(layoutInflater)
        dialogBinding.etArgs.setText(item.defaultArgs)
        dialogBinding.etEnvVars.setText(item.envVars)
        dialogBinding.etWorkDir.setText(item.workingDir)
        dialogBinding.etTimeout.setText(if (item.timeoutSeconds > 0) item.timeoutSeconds.toString() else "")
        dialogBinding.switchMountMaster.isChecked = item.mountMaster

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.options_dialog_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.options_save) { _, _ ->
                val timeout = dialogBinding.etTimeout.text?.toString()?.trim()?.toIntOrNull() ?: 0
                viewModel.updateExecutionOptions(
                    mountMaster = dialogBinding.switchMountMaster.isChecked,
                    defaultArgs = dialogBinding.etArgs.text?.toString().orEmpty(),
                    envVars = dialogBinding.etEnvVars.text?.toString().orEmpty(),
                    workingDir = dialogBinding.etWorkDir.text?.toString().orEmpty(),
                    timeoutSeconds = timeout
                )
                Snackbar.make(binding.detailCoordinator, R.string.msg_options_saved, Snackbar.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showRiskFindingsDialog(report: RiskReport) {
        if (report.findings.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.detail_risk_title)
                .setMessage(R.string.detail_risk_clean)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val message = report.findings.joinToString("\n\n") { f ->
            "[${f.level}] Line ${f.lineNumber}: ${f.title}\n${f.snippet}"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.detail_risk_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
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
        val baseRes = if (item.useRoot) {
            R.string.confirm_run_message_root
        } else {
            R.string.confirm_run_message_shell
        }
        val risk = viewModel.riskReport.value
        val fullMessage = buildString {
            append(getString(baseRes, item.displayName))
            if (item.defaultArgs.isNotBlank()) {
                append(getString(R.string.confirm_run_args_addon, item.defaultArgs))
            }
            if (item.useRoot && item.mountMaster) {
                append(getString(R.string.confirm_run_mount_master_addon))
            }
            if (risk.level != RiskLevel.LOW && risk.findings.isNotEmpty()) {
                append(getString(R.string.confirm_run_risk_addon, risk.level.name, risk.findings.size))
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.confirm_run_title)
            .setMessage(fullMessage)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_run_now) { _, _ ->
                lifecycleScope.launch {
                    when (viewModel.runScript()) {
                        ScriptDetailViewModel.RunLaunchResult.Started -> Unit
                        ScriptDetailViewModel.RunLaunchResult.Untrusted -> showUntrustedDialog(item)
                        ScriptDetailViewModel.RunLaunchResult.IntegrityMismatch ->
                            Snackbar.make(binding.detailCoordinator, R.string.msg_integrity_blocked, Snackbar.LENGTH_LONG).show()
                        ScriptDetailViewModel.RunLaunchResult.MissingScript ->
                            Snackbar.make(binding.detailCoordinator, R.string.msg_script_missing, Snackbar.LENGTH_LONG).show()
                        ScriptDetailViewModel.RunLaunchResult.AnotherRunning ->
                            Snackbar.make(binding.detailCoordinator, R.string.msg_another_running, Snackbar.LENGTH_LONG).show()
                    }
                }
            }
            .show()
    }

    private fun confirmDelete(item: ScriptItem) {
        val depPath = item.deployedPath
        if (!depPath.isNullOrBlank()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_dialog_title)
                .setMessage(getString(R.string.delete_dialog_with_tmp_message, item.displayName, depPath))
                .setNegativeButton(R.string.action_cancel, null)
                .setNeutralButton(R.string.action_delete_app_only) { _, _ ->
                    lifecycleScope.launch {
                        viewModel.deleteCurrentScript()
                        finish()
                    }
                }
                .setPositiveButton(R.string.action_delete_both) { _, _ ->
                    lifecycleScope.launch {
                        val app = application as ScriptManagerApp
                        app.rootCommandManager.removeFile(depPath, asRoot = true)
                        viewModel.deleteCurrentScript()
                        finish()
                    }
                }
                .show()
        } else {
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
    }

    private fun shareLogs() {
        val logText = buildPlainLogs(viewModel.execution.value)
        if (logText.isBlank()) {
            Snackbar.make(binding.detailCoordinator, R.string.msg_no_logs_to_share, Snackbar.LENGTH_SHORT).show()
            return
        }
        val title = viewModel.script.value?.displayName ?: "script"
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "$title execution log")
            putExtra(Intent.EXTRA_TEXT, logText)
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.action_share)))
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
