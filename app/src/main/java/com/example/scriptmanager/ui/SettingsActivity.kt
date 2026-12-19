package com.example.scriptmanager.ui

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.scriptmanager.R
import com.example.scriptmanager.ScriptManagerApp
import com.example.scriptmanager.data.RootCommandManager
import com.example.scriptmanager.databinding.ActivitySettingsBinding
import com.example.scriptmanager.util.AppPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private val app by lazy { application as ScriptManagerApp }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyWindowInsets()
        setupToolbar()
        loadValues()
        setupControls()
    }

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsCoordinator) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBarLayout.updatePadding(top = bars.top)
            binding.settingsScroll.updatePadding(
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

    private fun loadValues() {
        val defaultPerm = AppPreferences.getDefaultPermission(this)
        if (defaultPerm == AppPreferences.PERMISSION_755) {
            binding.chipPerm755.isChecked = true
        } else {
            binding.chipPerm700.isChecked = true
        }
        binding.etDeployDir.setText(AppPreferences.getDeployDir(this))
        val timeout = AppPreferences.getDefaultTimeoutSeconds(this)
        binding.etDefaultTimeout.setText(if (timeout > 0) timeout.toString() else "0")
        binding.switchDefaultMountMaster.isChecked = AppPreferences.isDefaultMountMaster(this)
    }

    private fun setupControls() {
        binding.btnChangeTheme.setOnClickListener {
            ThemeDialogHelper.show(this)
        }

        binding.btnSaveSettings.setOnClickListener {
            val deployDir = binding.etDeployDir.text?.toString()?.trim().orEmpty()
                .ifBlank { AppPreferences.DEFAULT_DEPLOY_DIR }
            if (!RootCommandManager.isSafeTargetDirectory(deployDir)) {
                Snackbar.make(
                    binding.settingsCoordinator,
                    getString(R.string.msg_unsafe_deploy_dir),
                    Snackbar.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            val selectedPerm = if (binding.chipPerm755.isChecked) {
                AppPreferences.PERMISSION_755
            } else {
                AppPreferences.PERMISSION_700
            }
            val timeout = binding.etDefaultTimeout.text?.toString()?.trim()?.toIntOrNull() ?: 0

            AppPreferences.setDefaultPermission(this, selectedPerm)
            AppPreferences.setDeployDir(this, deployDir)
            AppPreferences.setDefaultTimeoutSeconds(this, timeout)
            AppPreferences.setDefaultMountMaster(this, binding.switchDefaultMountMaster.isChecked)

            Snackbar.make(binding.settingsCoordinator, R.string.msg_settings_saved, Snackbar.LENGTH_SHORT).show()
        }

        binding.btnClearAllHistory.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.history_clear_title)
                .setMessage(R.string.settings_clear_all_history_confirm)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_clear) { _, _ ->
                    lifecycleScope.launch {
                        app.historyRepository.clearAll()
                        Snackbar.make(
                            binding.settingsCoordinator,
                            R.string.msg_history_cleared,
                            Snackbar.LENGTH_SHORT
                        ).show()
                    }
                }
                .show()
        }

        binding.btnClearTerminalHistory.setOnClickListener {
            AppPreferences.clearTerminalHistory(this)
            Snackbar.make(
                binding.settingsCoordinator,
                R.string.msg_cmd_history_cleared,
                Snackbar.LENGTH_SHORT
            ).show()
        }
    }
}
