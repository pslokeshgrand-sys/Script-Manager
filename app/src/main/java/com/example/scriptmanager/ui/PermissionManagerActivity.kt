package com.example.scriptmanager.ui

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.scriptmanager.R
import com.example.scriptmanager.ScriptManagerApp
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.databinding.ActivityPermissionManagerBinding
import com.example.scriptmanager.ui.adapter.PermissionAdapter
import com.example.scriptmanager.ui.adapter.ScriptPermissionRow
import com.example.scriptmanager.util.AppPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class PermissionManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPermissionManagerBinding
    private val app by lazy { application as ScriptManagerApp }

    private val adapter by lazy {
        PermissionAdapter(
            onDeployClick = { script -> confirmDeploy(script) },
            onSetModeClick = { script, mode -> confirmChmod(script, mode) },
            onResetClick = { script -> confirmReset(script) },
            onCleanupTmpClick = { script -> confirmCleanupTmp(script) }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPermissionManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyWindowInsets()
        setupToolbar()
        binding.rvPermissions.apply {
            layoutManager = LinearLayoutManager(this@PermissionManagerActivity)
            adapter = this@PermissionManagerActivity.adapter
        }
        updateBanner()
        observeScripts()
    }

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.permissionCoordinator) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBarLayout.updatePadding(top = bars.top)
            binding.permissionContent.updatePadding(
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
    }

    private fun updateBanner() {
        val defaultPerm = AppPreferences.getDefaultPermission(this)
        val deployDir = AppPreferences.getDeployDir(this)
        binding.tvPermissionsSummary.text = getString(
            R.string.permissions_info_banner_fmt,
            defaultPerm,
            deployDir
        )
    }

    private fun observeScripts() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.scriptRepository.scripts.collect { scripts ->
                    refreshRows(scripts)
                }
            }
        }
    }

    private fun refreshRows(scripts: List<ScriptItem>) {
        if (scripts.isEmpty()) {
            adapter.submitList(emptyList())
            binding.tvPermissionsEmpty.visibility = View.VISIBLE
            binding.rvPermissions.visibility = View.GONE
            return
        }
        binding.tvPermissionsEmpty.visibility = View.GONE
        binding.rvPermissions.visibility = View.VISIBLE

        lifecycleScope.launch {
            val rows = scripts.map { script ->
                val appFile = app.scriptRepository.getScriptFile(script)
                val appInfo = app.rootCommandManager.inspectFile(appFile.absolutePath, useRootIfAvailable = false)
                val depInfo = script.deployedPath?.let { depPath ->
                    app.rootCommandManager.inspectFile(depPath, useRootIfAvailable = true)
                }
                ScriptPermissionRow(script, appInfo, depInfo)
            }
            adapter.submitList(rows)
        }
    }

    private fun confirmDeploy(script: ScriptItem) {
        val targetDir = AppPreferences.getDeployDir(this)
        val defaultPerm = AppPreferences.getDefaultPermission(this)
        val targetPath = "$targetDir/${script.displayName}"
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_deploy_title)
            .setMessage(getString(R.string.dialog_deploy_message, script.displayName, targetPath, defaultPerm))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_copy_to_tmp) { _, _ ->
                lifecycleScope.launch {
                    val srcFile = app.scriptRepository.getScriptFile(script)
                    app.rootCommandManager.copyToDirectory(srcFile, targetDir, script.displayName, defaultPerm)
                        .onSuccess { destPath ->
                            app.scriptRepository.setDeployedPath(script.id, destPath)
                            app.scriptRepository.setPermissionMode(script.id, defaultPerm)
                            refreshRows(app.scriptRepository.scripts.value)
                            Snackbar.make(
                                binding.permissionCoordinator,
                                getString(R.string.msg_deployed_ok, destPath, defaultPerm),
                                Snackbar.LENGTH_LONG
                            ).show()
                        }
                        .onFailure { err ->
                            Snackbar.make(
                                binding.permissionCoordinator,
                                err.message ?: getString(R.string.msg_root_required_action),
                                Snackbar.LENGTH_LONG
                            ).show()
                        }
                }
            }
            .show()
    }

    private fun confirmChmod(script: ScriptItem, mode: String) {
        val targetLabel = script.deployedPath?.let { "both app copy and $it" } ?: "app copy"
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.dialog_chmod_title, mode))
            .setMessage(getString(R.string.dialog_chmod_message, script.displayName, mode, targetLabel))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(getString(R.string.action_apply)) { _, _ ->
                applyPermissions(script, mode)
            }
            .show()
    }

    private fun confirmReset(script: ScriptItem) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_reset_perm_title)
            .setMessage(getString(R.string.dialog_reset_perm_message, script.displayName))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_reset_perm) { _, _ ->
                applyPermissions(script, AppPreferences.PERMISSION_700)
            }
            .show()
    }

    private fun applyPermissions(script: ScriptItem, mode: String) {
        lifecycleScope.launch {
            val appFile = app.scriptRepository.getScriptFile(script)
            val appRes = app.rootCommandManager.setPermissions(appFile.absolutePath, mode, asRoot = false)
            var failureMessage = appRes.exceptionOrNull()?.message

            val depPath = script.deployedPath
            if (!depPath.isNullOrBlank()) {
                val depRes = app.rootCommandManager.setPermissions(depPath, mode, asRoot = true)
                if (depRes.isFailure) {
                    failureMessage = depRes.exceptionOrNull()?.message
                }
            }

            if (failureMessage == null) {
                app.scriptRepository.setPermissionMode(script.id, mode)
                refreshRows(app.scriptRepository.scripts.value)
                Snackbar.make(
                    binding.permissionCoordinator,
                    getString(R.string.msg_chmod_ok, mode),
                    Snackbar.LENGTH_SHORT
                ).show()
            } else {
                refreshRows(app.scriptRepository.scripts.value)
                Snackbar.make(binding.permissionCoordinator, failureMessage, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmCleanupTmp(script: ScriptItem) {
        val depPath = script.deployedPath ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_cleanup_tmp_title)
            .setMessage(getString(R.string.dialog_cleanup_tmp_message, depPath))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_cleanup_tmp) { _, _ ->
                lifecycleScope.launch {
                    app.rootCommandManager.removeFile(depPath, asRoot = true)
                        .onSuccess {
                            app.scriptRepository.setDeployedPath(script.id, null)
                            refreshRows(app.scriptRepository.scripts.value)
                            Snackbar.make(
                                binding.permissionCoordinator,
                                R.string.msg_cleanup_ok,
                                Snackbar.LENGTH_SHORT
                            ).show()
                        }
                        .onFailure { err ->
                            Snackbar.make(
                                binding.permissionCoordinator,
                                err.message ?: getString(R.string.msg_root_required_action),
                                Snackbar.LENGTH_LONG
                            ).show()
                        }
                }
            }
            .show()
    }
}
