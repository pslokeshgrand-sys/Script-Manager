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
import com.example.scriptmanager.databinding.ActivityMainBinding
import com.example.scriptmanager.ui.ScriptDetailActivity
import com.example.scriptmanager.ui.ThemeDialogHelper
import com.example.scriptmanager.ui.adapter.ScriptAdapter
import com.example.scriptmanager.ui.state.MainUiState
import com.example.scriptmanager.ui.state.ScriptFilter
import com.example.scriptmanager.viewmodel.MainViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val viewModel: MainViewModel by viewModels {
        val app = application as ScriptManagerApp
        MainViewModel.Factory(app.scriptRepository, app.rootDetector, app.scriptRunner)
    }

    private val scriptAdapter by lazy {
        ScriptAdapter(
            onScriptClick = { item -> openScriptDetail(item) },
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
            val fabParams = binding.fabImport.layoutParams as? androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams
            fabParams?.let {
                val baseMargin = (16 * resources.displayMetrics.density).toInt()
                it.bottomMargin = baseMargin + bars.bottom
                it.rightMargin = baseMargin + bars.right
                binding.fabImport.layoutParams = it
            }
            insets
        }
    }

    private fun setupToolbar() {
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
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
        val launchImport = {
            importScriptLauncher.launch(arrayOf("*/*"))
        }
        binding.fabImport.setOnClickListener { launchImport() }
        binding.btnEmptyImport.setOnClickListener { launchImport() }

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
                R.id.chipTrusted -> ScriptFilter.TRUSTED
                R.id.chipUntrusted -> ScriptFilter.UNTRUSTED
                else -> ScriptFilter.ALL
            }
            viewModel.setFilter(selectedFilter)
        }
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
        when (status) {
            RootStatus.Checking -> {
                binding.tvRootTitle.text = getString(R.string.root_status_checking)
                binding.tvRootDescription.text = getString(R.string.root_desc_checking)
                binding.btnVerifyRoot.isEnabled = false
                binding.btnVerifyRoot.text = getString(R.string.action_verify)
                binding.ivRootIcon.setImageResource(R.drawable.ic_shield_check)
                binding.ivRootIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.md_theme_primary)
                )
            }
            is RootStatus.Granted -> {
                binding.tvRootTitle.text = getString(R.string.root_status_granted)
                binding.tvRootDescription.text = getString(R.string.root_desc_granted)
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
                binding.btnVerifyRoot.isEnabled = true
                binding.btnVerifyRoot.text = getString(R.string.action_verify)
                binding.ivRootIcon.setImageResource(R.drawable.ic_shield_alert)
                binding.ivRootIcon.imageTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.md_theme_error)
                )
            }
            RootStatus.NotFound -> {
                binding.tvRootTitle.text = getString(R.string.root_status_not_found)
                binding.tvRootDescription.text = getString(R.string.root_desc_not_found)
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
                binding.btnEmptyImport.visibility = View.GONE
            } else {
                binding.tvEmptyTitle.text = getString(R.string.empty_title)
                binding.tvEmptySubtitle.text = getString(R.string.empty_subtitle)
                binding.btnEmptyImport.visibility = View.VISIBLE
            }
        }
    }

    private fun openScriptDetail(item: ScriptItem) {
        val intent = Intent(this, ScriptDetailActivity::class.java).apply {
            putExtra(ScriptDetailActivity.EXTRA_SCRIPT_ID, item.id)
        }
        startActivity(intent)
    }

    private fun confirmDelete(item: ScriptItem) {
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
