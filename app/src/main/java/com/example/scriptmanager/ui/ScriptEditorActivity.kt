package com.example.scriptmanager.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ArrayAdapter
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.example.scriptmanager.R
import com.example.scriptmanager.ScriptManagerApp
import com.example.scriptmanager.data.ScriptAnalyzer
import com.example.scriptmanager.data.model.RiskLevel
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.data.model.ScriptTemplate
import com.example.scriptmanager.databinding.ActivityScriptEditorBinding
import com.example.scriptmanager.util.Formatters
import com.example.scriptmanager.util.ShellSyntaxHighlighter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets

class ScriptEditorActivity : AppCompatActivity() {

    private lateinit var binding: ActivityScriptEditorBinding
    private val app by lazy { application as ScriptManagerApp }

    private val editingScriptId: String? by lazy {
        intent.getStringExtra(EXTRA_SCRIPT_ID)?.takeIf { it.isNotBlank() }
    }
    private val initialTemplateId: String? by lazy {
        intent.getStringExtra(EXTRA_TEMPLATE_ID)?.takeIf { it.isNotBlank() }
    }

    private var originalName = ""
    private var originalCategory = ScriptItem.DEFAULT_CATEGORY
    private var originalDescription = ""
    private var originalContent = ""
    private var pendingRootDefault = false
    private var isDirty = false
    private var suppressWatcher = false

    private val handler = Handler(Looper.getMainLooper())
    private val highlightRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            val editable = binding.etCode.text ?: return@Runnable
            suppressWatcher = true
            ShellSyntaxHighlighter.highlightEditable(this, editable)
            suppressWatcher = false
            updateEditorStats(editable.toString())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityScriptEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyWindowInsets()
        setupCategoryDropdown()
        setupToolbar()
        setupWatchers()
        setupBackGuard()
        loadInitialData()
    }

    override fun onDestroy() {
        handler.removeCallbacks(highlightRunnable)
        super.onDestroy()
    }

    private fun applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.editorCoordinator) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            binding.appBarLayout.updatePadding(top = bars.top)
            binding.editorContent.updatePadding(
                left = bars.left,
                right = bars.right,
                bottom = maxOf(bars.bottom, ime.bottom)
            )
            insets
        }
    }

    private fun setupCategoryDropdown() {
        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_dropdown_item_1line,
            ScriptItem.PRESET_CATEGORIES
        )
        binding.actvCategory.setAdapter(adapter)
        binding.actvCategory.setText(ScriptItem.DEFAULT_CATEGORY, false)
    }

    private fun setupToolbar() {
        binding.toolbar.title = if (editingScriptId != null) {
            getString(R.string.editor_title_edit)
        } else {
            getString(R.string.editor_title_new)
        }
        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_save -> {
                    saveScript()
                    true
                }
                R.id.action_templates -> {
                    showTemplatePicker()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupWatchers() {
        binding.etFileName.doAfterTextChanged { if (!suppressWatcher) markDirty() }
        binding.etDescription.doAfterTextChanged { if (!suppressWatcher) markDirty() }
        binding.actvCategory.doAfterTextChanged { if (!suppressWatcher) markDirty() }
        binding.etCode.doAfterTextChanged { editable ->
            if (suppressWatcher) return@doAfterTextChanged
            markDirty()
            val text = editable?.toString().orEmpty()
            binding.tvLineNumbers.text = Formatters.buildLineNumbersOnly(text.count { it == '\n' } + 1)
            handler.removeCallbacks(highlightRunnable)
            handler.postDelayed(highlightRunnable, HIGHLIGHT_DEBOUNCE_MS)
        }
    }

    private fun setupBackGuard() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!isDirty) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    return
                }
                MaterialAlertDialogBuilder(this@ScriptEditorActivity)
                    .setTitle(R.string.editor_unsaved_title)
                    .setMessage(R.string.editor_unsaved_message)
                    .setNegativeButton(R.string.action_keep_editing, null)
                    .setPositiveButton(R.string.action_discard) { _, _ ->
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                    .show()
            }
        })
    }

    private fun loadInitialData() {
        val scriptId = editingScriptId
        if (scriptId != null) {
            val item = app.scriptRepository.getScriptById(scriptId)
            if (item == null) {
                finish()
                return
            }
            lifecycleScope.launch {
                val content = app.scriptRepository.readScriptContent(item).getOrDefault("")
                applyValues(
                    name = item.displayName,
                    category = item.category,
                    description = item.description,
                    content = content,
                    isBaseline = true
                )
            }
        } else {
            val template = initialTemplateId?.let { id ->
                ScriptTemplate.ALL.firstOrNull { it.id == id }
            }
            if (template != null) {
                pendingRootDefault = template.useRoot
                applyValues(
                    name = template.fileName,
                    category = template.category,
                    description = template.subtitle,
                    content = template.content,
                    isBaseline = true
                )
            } else {
                applyValues(
                    name = "new_script.sh",
                    category = ScriptItem.DEFAULT_CATEGORY,
                    description = "",
                    content = "#!/system/bin/sh\n\n",
                    isBaseline = true
                )
            }
        }
    }

    private fun applyValues(
        name: String,
        category: String,
        description: String,
        content: String,
        isBaseline: Boolean
    ) {
        suppressWatcher = true
        binding.etFileName.setText(name)
        binding.actvCategory.setText(category, false)
        binding.etDescription.setText(description)
        binding.etCode.setText(content)
        binding.tvLineNumbers.text = Formatters.buildLineNumbersOnly(content.count { it == '\n' } + 1)
        binding.etCode.text?.let { ShellSyntaxHighlighter.highlightEditable(this, it) }
        updateEditorStats(content)
        suppressWatcher = false

        if (isBaseline) {
            originalName = name
            originalCategory = category
            originalDescription = description
            originalContent = content
            isDirty = false
        } else {
            markDirty()
        }
    }

    private fun markDirty() {
        val currentName = binding.etFileName.text?.toString().orEmpty()
        val currentCategory = binding.actvCategory.text?.toString().orEmpty()
        val currentDesc = binding.etDescription.text?.toString().orEmpty()
        val currentCode = binding.etCode.text?.toString().orEmpty()
        isDirty = currentName != originalName ||
            currentCategory != originalCategory ||
            currentDesc != originalDescription ||
            currentCode != originalContent
    }

    private fun updateEditorStats(content: String) {
        val lines = Formatters.countLines(content).coerceAtLeast(1)
        val bytes = content.toByteArray(StandardCharsets.UTF_8).size.toLong()
        binding.tvEditorStats.text = "$lines line(s) • ${Formatters.formatFileSize(bytes)}"

        val risk = ScriptAnalyzer.analyze(content)
        when (risk.level) {
            RiskLevel.HIGH -> {
                binding.chipEditorRisk.text = getString(R.string.label_risk_high)
                binding.chipEditorRisk.setChipBackgroundColorResource(R.color.md_theme_errorContainer)
                binding.chipEditorRisk.setTextColor(ContextCompat.getColor(this, R.color.md_theme_error))
            }
            RiskLevel.MEDIUM -> {
                binding.chipEditorRisk.text = getString(R.string.label_risk_medium)
                binding.chipEditorRisk.setChipBackgroundColorResource(R.color.status_warning_container)
                binding.chipEditorRisk.setTextColor(ContextCompat.getColor(this, R.color.status_warning))
            }
            RiskLevel.LOW -> {
                binding.chipEditorRisk.text = getString(R.string.label_risk_low)
                binding.chipEditorRisk.setChipBackgroundColorResource(R.color.status_success_container)
                binding.chipEditorRisk.setTextColor(ContextCompat.getColor(this, R.color.status_success))
            }
        }
    }

    private fun showTemplatePicker() {
        val templates = ScriptTemplate.ALL
        val labels = templates.map { "${it.title} — ${it.subtitle}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.editor_templates)
            .setItems(labels) { _, which ->
                val t = templates[which]
                pendingRootDefault = t.useRoot
                applyValues(
                    name = binding.etFileName.text?.toString()?.takeIf { editingScriptId != null } ?: t.fileName,
                    category = t.category,
                    description = t.subtitle,
                    content = t.content,
                    isBaseline = false
                )
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun saveScript() {
        val rawName = binding.etFileName.text?.toString().orEmpty().ifBlank { "script.sh" }
        val category = binding.actvCategory.text?.toString().orEmpty().ifBlank { ScriptItem.DEFAULT_CATEGORY }
        val description = binding.etDescription.text?.toString().orEmpty()
        val content = binding.etCode.text?.toString().orEmpty()

        lifecycleScope.launch {
            val editId = editingScriptId
            if (editId != null) {
                app.scriptRepository.updateScript(editId, rawName, content, category, description)
                    .onSuccess { contentChanged ->
                        isDirty = false
                        val msg = if (contentChanged) {
                            getString(R.string.msg_script_saved_trust_revoked)
                        } else {
                            getString(R.string.msg_script_saved, Formatters.sanitizeFileName(rawName))
                        }
                        android.widget.Toast.makeText(
                            this@ScriptEditorActivity,
                            msg,
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                        finish()
                    }
                    .onFailure { error ->
                        Snackbar.make(
                            binding.editorCoordinator,
                            error.message ?: "Save failed",
                            Snackbar.LENGTH_LONG
                        ).show()
                    }
            } else {
                app.scriptRepository.createScript(
                    rawName = rawName,
                    rawContent = content,
                    category = category,
                    description = description,
                    useRoot = pendingRootDefault
                ).onSuccess { created ->
                    isDirty = false
                    val intent = Intent(this@ScriptEditorActivity, ScriptDetailActivity::class.java).apply {
                        putExtra(ScriptDetailActivity.EXTRA_SCRIPT_ID, created.id)
                    }
                    startActivity(intent)
                    finish()
                }.onFailure { error ->
                    Snackbar.make(
                        binding.editorCoordinator,
                        error.message ?: "Save failed",
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    companion object {
        const val EXTRA_SCRIPT_ID = "extra_script_id"
        const val EXTRA_TEMPLATE_ID = "extra_template_id"
        private const val HIGHLIGHT_DEBOUNCE_MS = 220L
    }
}
