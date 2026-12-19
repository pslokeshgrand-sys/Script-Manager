package com.example.scriptmanager

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.scriptmanager.data.model.RootStatus
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.data.model.ScriptTemplate
import com.example.scriptmanager.databinding.ActivityMainBinding
import com.example.scriptmanager.ui.ExecutionHistoryActivity
import com.example.scriptmanager.ui.PermissionManagerActivity
import com.example.scriptmanager.ui.ScriptDetailActivity
import com.example.scriptmanager.ui.ScriptEditorActivity
import com.example.scriptmanager.ui.SettingsActivity
import com.example.scriptmanager.ui.TerminalActivity
import com.example.scriptmanager.ui.ThemeDialogHelper
import com.example.scriptmanager.ui.adapter.ScriptAdapter
import com.example.scriptmanager.ui.state.MainUiState
import com.example.scriptmanager.ui.state.ScriptFilter
import com.example.scriptmanager.ui.state.ScriptSort
import com.example.scriptmanager.viewmodel.MainViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val viewModel: MainViewModel by viewModels {
        val app = application as ScriptManagerApp
        MainViewModel.Factory(app.scriptRepository, app.rootDetector, app.scriptRunner)
    }

    private val scriptAdapter by lazy {
        ScriptAdapter(
            onScriptClick = { item -> openScriptDetail(item) },
            onEditClick = { item -> openScriptEditor(item.id) },
            onTogglePin = { item -> viewModel.togglePin(item) },
            onToggleTrust = { item -> viewModel.toggleTrust(item) },
            onDeleteClick = { item -> confirmDelete(item) }
        )
    }

    private val importScriptLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            viewModel.importScript(uri)
                .onSuccess { imported ->
                    Snackbar.make(
                        binding.rootCoordinator,
                        getString(R.string.msg_import_success, imported.displayName),
                        Snackbar.LENGTH_LONG
                    ).setAction(R.string.action_open) {
                        openScriptDetail(imported)
                    }.show()
                }
                .onFailure { error ->
                    val msg = error.message ?: getString(R.string.msg_import_invalid)
                    Snackbar.make(
                        binding.rootCoordinator,
                        getString(R.string.msg_import_error, msg),
                        Snackbar.LENGTH_LONG
                    ).show()
                }
        }
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            try {
                val json = viewModel.exportBackupJson()
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(StandardCharsets.UTF_8))
                } ?: error("Unable to open output stream")
                Snackbar.make(binding.rootCoordinator, R.string.msg_backup_exported, Snackbar.LENGTH_LONG).show()
            } catch (e: Exception) {
                Snackbar.make(
                    binding.rootCoordinator,
                    getString(R.string.msg_backup_failed, e.message ?: "unknown"),
                    Snackbar.LENGTH_LONG
                ).show()
            }
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            try {
                val json = contentResolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(StandardCharsets.UTF_8).readText()
                } ?: error("Unable to read backup file")
                viewModel.importBackupJson(json)
                    .onSuccess { count ->
                        Snackbar.make(
                            binding.rootCoordinator,
                            getString(R.string.msg_backup_imported, count),
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
                    .onFailure { error ->
                        Snackbar.make(
                            binding.rootCoordinator,
                            getString(R.string.msg_backup_failed, error.message ?: "invalid JSON"),
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
            } catch (e: Exception) {
                Snackbar.make(
                    binding.rootCoordinator,
                    getString(R.string.msg_backup_failed, e.message ?: "unknown"),
                    Snackbar.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyWindowInsets()
        setupToolbar()
        setupRecyclerView()
        setupControls()
        observeState()
    }

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootCoordinator) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBarLayout.updatePadding(top = bars.top)
            binding.mainContent.updatePadding(left = bars.left, right = bars.right)
            binding.rvScripts.updatePadding(
                bottom = resources.getDimensionPixelSize(R.dimen.fab_bottom_clearance) + bars.bottom
            )
            val fabParams = binding.fabAdd.layoutParams as? androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams
            fabParams?.let {
                val baseMargin = (16 * resources.displayMetrics.density).toInt()
                it.bottomMargin = baseMargin + bars.bottom
                it.rightMargin = baseMargin + bars.right
                binding.fabAdd.layoutParams = it
            }
            insets
        }
    }

    private fun setupToolbar() {
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_sort -> {
                    showSortDialog()
                    true
                }
                R.id.action_backup_export -> {
                    val fileName = "root_script_manager_backup_${System.currentTimeMillis() / 1000}.json"
                    exportBackupLauncher.launch(fileName)
                    true
                }
                R.id.action_backup_import -> {
                    importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                    true
                }
                R.id.action_theme -> {
                    ThemeDialogHelper.show(this)
                    true
                }
                else -> false
            }
        }
    }

    private fun setupRecyclerView() {
        binding.rvScripts.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = scriptAdapter
            setHasFixedSize(false)
        }
    }

    private fun setupControls() {
        binding.fabAdd.setOnClickListener { showAddScriptDialog() }
        binding.btnEmptyImport.setOnClickListener { importScriptLauncher.launch(arrayOf("*/*")) }
        binding.btnEmptyNew.setOnClickListener { showTemplatePicker() }

        binding.btnNavTerminal.setOnClickListener {
            startActivity(Intent(this, TerminalActivity::class.java))
        }
        binding.btnNavPermissions.setOnClickListener {
            startActivity(Intent(this, PermissionManagerActivity::class.java))
        }
        binding.btnNavLogs.setOnClickListener {
            startActivity(Intent(this, ExecutionHistoryActivity::class.java))
        }
        binding.btnNavSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnVerifyRoot.setOnClickListener {
            val status = viewModel.uiState.value.rootStatus
            if (status is RootStatus.Available || status is RootStatus.Denied) {
                viewModel.verifyRootAccess()
            } else {
                viewModel.checkRootPassive()
            }
        }

        binding.etSearch.doAfterTextChanged { text ->
            viewModel.setQuery(text?.toString().orEmpty())
        }

        binding.chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            val selectedFilter = when (checkedIds.firstOrNull()) {
                R.id.chipPinned -> ScriptFilter.PINNED
                R.id.chipTrusted -> ScriptFilter.TRUSTED
                R.id.chipRoot -> ScriptFilter.ROOT
                R.id.chipUntrusted -> ScriptFilter.UNTRUSTED
                else -> ScriptFilter.ALL
            }
            viewModel.setFilter(selectedFilter)
        }
    }

    private fun showAddScriptDialog() {
        val options = arrayOf(
            getString(R.string.action_import_file),
            getString(R.string.new_script),
            getString(R.string.action_choose_template)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.app_name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> importScriptLauncher.launch(arrayOf("*/*"))
                    1 -> openScriptEditor(null)
                    2 -> showTemplatePicker()
                }
            }
            .show()
    }

    private fun showTemplatePicker() {
        val templates = ScriptTemplate.ALL
        val labels = templates.map { "${it.title} — ${it.subtitle}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.editor_templates)
            .setItems(labels) { _, which ->
                val template = templates[which]
                val intent = Intent(this, ScriptEditorActivity::class.java).apply {
                    putExtra(ScriptEditorActivity.EXTRA_TEMPLATE_ID, template.id)
                }
                startActivity(intent)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun showSortDialog() {
        val items = arrayOf(
            getString(R.string.sort_recent),
            getString(R.string.sort_name),
            getString(R.string.sort_last_run),
            getString(R.string.sort_risk)
        )
        val currentIdx = viewModel.uiState.value.sort.ordinal
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.action_sort)
            .setSingleChoiceItems(items, currentIdx) { dialog, which ->
                viewModel.setSort(ScriptSort.entries[which])
                dialog.dismiss()
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    renderRootStatus(state.rootStatus)
                    renderScripts(state)
                }
            }
        }
    }

    private fun renderRootStatus(status: RootStatus) {
        val envSummary = status.rootEnvironment.summary()
        when (status) {
            RootStatus.Checking -> {
                binding.tvRootTitle.text = getString(R.string.root_status_checking)
                binding.tvRootDescription.text = getString(R.string.root_desc_checking)
                binding.tvRootEnv.visibility = View.GONE
                binding.btnVerifyRoot.isEnabled = false
                binding.btnVerifyRoot.text = getString(R.string.action_verify)
                binding.ivRootIcon.setImageResource(R.drawable.ic_shield_check)
                binding.ivRootIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.md_theme_primary)
                )
            }
            is RootStatus.Granted -> {
                binding.tvRootTitle.text = getString(R.string.root_status_granted)
                binding.tvRootDescription.text = getString(R.string.root_desc_granted, status.suPath)
                binding.tvRootEnv.text = envSummary
                binding.tvRootEnv.visibility = if (envSummary.isNotBlank()) View.VISIBLE else View.GONE
                binding.btnVerifyRoot.isEnabled = true
                binding.btnVerifyRoot.text = getString(R.string.action_recheck)
                binding.ivRootIcon.setImageResource(R.drawable.ic_shield_check)
                binding.ivRootIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.status_success)
                )
            }
            is RootStatus.Available -> {
                binding.tvRootTitle.text = getString(R.string.root_status_available)
                binding.tvRootDescription.text = getString(R.string.root_desc_available, status.suPath)
                binding.tvRootEnv.text = envSummary
                binding.tvRootEnv.visibility = if (envSummary.isNotBlank()) View.VISIBLE else View.GONE
                binding.btnVerifyRoot.isEnabled = true
                binding.btnVerifyRoot.text = getString(R.string.action_verify)
                binding.ivRootIcon.setImageResource(R.drawable.ic_shield_alert)
                binding.ivRootIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.status_warning)
                )
            }
            is RootStatus.Denied -> {
                binding.tvRootTitle.text = getString(R.string.root_status_denied)
                binding.tvRootDescription.text = getString(R.string.root_desc_denied)
                binding.tvRootEnv.text = envSummary
                binding.tvRootEnv.visibility = if (envSummary.isNotBlank()) View.VISIBLE else View.GONE
                binding.btnVerifyRoot.isEnabled = true
                binding.btnVerifyRoot.text = getString(R.string.action_verify)
                binding.ivRootIcon.setImageResource(R.drawable.ic_shield_alert)
                binding.ivRootIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.md_theme_error)
                )
            }
            is RootStatus.NotFound -> {
                binding.tvRootTitle.text = getString(R.string.root_status_not_found)
                binding.tvRootDescription.text = getString(R.string.root_desc_not_found)
                binding.tvRootEnv.text = envSummary
                binding.tvRootEnv.visibility = if (envSummary.isNotBlank()) View.VISIBLE else View.GONE
                binding.btnVerifyRoot.isEnabled = true
                binding.btnVerifyRoot.text = getString(R.string.action_recheck)
                binding.ivRootIcon.setImageResource(R.drawable.ic_terminal)
                binding.ivRootIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.md_theme_secondary)
                )
            }
        }
    }

    private fun renderScripts(state: MainUiState) {
        scriptAdapter.runningScriptId = state.runningScriptId
        scriptAdapter.submitList(state.visibleScripts)

        val isEmpty = state.visibleScripts.isEmpty()
        binding.emptyState.visibility = if (isEmpty) View.VISIBLE else View.GONE
        binding.rvScripts.visibility = if (isEmpty) View.GONE else View.VISIBLE

        if (isEmpty) {
            if (state.isFiltered && state.allScripts.isNotEmpty()) {
                binding.tvEmptyTitle.text = getString(R.string.empty_search_title)
                binding.tvEmptySubtitle.text = getString(R.string.empty_search_subtitle)
                binding.emptyActions.visibility = View.GONE
            } else {
                binding.tvEmptyTitle.text = getString(R.string.empty_title)
                binding.tvEmptySubtitle.text = getString(R.string.empty_subtitle)
                binding.emptyActions.visibility = View.VISIBLE
            }
        }
    }

    private fun openScriptDetail(item: ScriptItem) {
        val intent = Intent(this, ScriptDetailActivity::class.java).apply {
            putExtra(ScriptDetailActivity.EXTRA_SCRIPT_ID, item.id)
        }
        startActivity(intent)
    }

    private fun openScriptEditor(scriptId: String?) {
        val intent = Intent(this, ScriptEditorActivity::class.java).apply {
            if (scriptId != null) {
                putExtra(ScriptEditorActivity.EXTRA_SCRIPT_ID, scriptId)
            }
        }
        startActivity(intent)
    }

    private fun confirmDelete(item: ScriptItem) {
        val depPath = item.deployedPath
        if (!depPath.isNullOrBlank()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_dialog_title)
                .setMessage(getString(R.string.delete_dialog_with_tmp_message, item.displayName, depPath))
                .setNegativeButton(R.string.action_cancel, null)
                .setNeutralButton(R.string.action_delete_app_only) { _, _ ->
                    viewModel.deleteScript(item)
                    Snackbar.make(
                        binding.rootCoordinator,
                        getString(R.string.msg_script_deleted, item.displayName),
                        Snackbar.LENGTH_SHORT
                    ).show()
                }
                .setPositiveButton(R.string.action_delete_both) { _, _ ->
                    lifecycleScope.launch {
                        val app = application as ScriptManagerApp
                        app.rootCommandManager.removeFile(depPath, asRoot = true)
                        viewModel.deleteScript(item)
                        Snackbar.make(
                            binding.rootCoordinator,
                            getString(R.string.msg_script_deleted, item.displayName),
                            Snackbar.LENGTH_SHORT
                        ).show()
                    }
                }
                .show()
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_dialog_title)
                .setMessage(getString(R.string.delete_dialog_message, item.displayName))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_delete) { _, _ ->
                    viewModel.deleteScript(item)
                    Snackbar.make(
                        binding.rootCoordinator,
                        getString(R.string.msg_script_deleted, item.displayName),
                        Snackbar.LENGTH_SHORT
                    ).show()
                }
                .show()
        }
    }
}
