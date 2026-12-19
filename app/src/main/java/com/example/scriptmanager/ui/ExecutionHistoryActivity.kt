package com.example.scriptmanager.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import com.example.scriptmanager.data.model.ExecutionRecord
import com.example.scriptmanager.databinding.ActivityExecutionHistoryBinding
import com.example.scriptmanager.ui.adapter.ExecutionHistoryAdapter
import com.example.scriptmanager.util.Formatters
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class ExecutionHistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityExecutionHistoryBinding
    private val app by lazy { application as ScriptManagerApp }

    private val scriptId: String by lazy {
        intent.getStringExtra(EXTRA_SCRIPT_ID).orEmpty()
    }
    private val scriptName: String by lazy {
        intent.getStringExtra(EXTRA_SCRIPT_NAME).orEmpty()
    }

    private val adapter by lazy {
        ExecutionHistoryAdapter { record -> showLogDialog(record) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityExecutionHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyWindowInsets()
        setupToolbar()
        binding.rvHistory.apply {
            layoutManager = LinearLayoutManager(this@ExecutionHistoryActivity)
            adapter = this@ExecutionHistoryActivity.adapter
        }
        observeHistory()
    }

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.historyCoordinator) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.appBarLayout.updatePadding(top = bars.top)
            binding.historyContent.updatePadding(
                left = bars.left,
                right = bars.right,
                bottom = bars.bottom
            )
            insets
        }
    }

    private fun setupToolbar() {
        if (scriptName.isNotBlank()) {
            binding.toolbar.subtitle = scriptName
        }
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_clear_history -> {
                    confirmClearHistory()
                    true
                }
                else -> false
            }
        }
    }

    private fun observeHistory() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.historyRepository.records
                    .map { all ->
                        if (scriptId.isBlank()) all else all.filter { it.scriptId == scriptId }
                    }
                    .collect { filtered ->
                        adapter.submitList(filtered)
                        val isEmpty = filtered.isEmpty()
                        binding.emptyHistory.visibility = if (isEmpty) View.VISIBLE else View.GONE
                        binding.rvHistory.visibility = if (isEmpty) View.GONE else View.VISIBLE
                    }
            }
        }
    }

    private fun showLogDialog(record: ExecutionRecord) {
        val text = record.logPreview.ifBlank { getString(R.string.detail_log_empty) }
        val title = "${record.scriptName} — ${Formatters.formatTimestamp(record.startedAtMillis)}"
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(text)
            .setNeutralButton(R.string.action_share) { _, _ ->
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                startActivity(Intent.createChooser(intent, getString(R.string.action_share)))
            }
            .setNegativeButton(R.string.action_copy) { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Run Log", text))
                Snackbar.make(binding.historyCoordinator, R.string.msg_copied, Snackbar.LENGTH_SHORT).show()
            }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun confirmClearHistory() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.history_clear_title)
            .setMessage(R.string.history_clear_message)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_clear) { _, _ ->
                lifecycleScope.launch {
                    if (scriptId.isBlank()) {
                        app.historyRepository.clearAll()
                    } else {
                        app.historyRepository.clearForScript(scriptId)
                    }
                }
            }
            .show()
    }

    companion object {
        const val EXTRA_SCRIPT_ID = "extra_script_id"
        const val EXTRA_SCRIPT_NAME = "extra_script_name"
    }
}
