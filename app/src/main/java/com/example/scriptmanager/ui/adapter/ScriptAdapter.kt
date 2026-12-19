package com.example.scriptmanager.ui.adapter

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.scriptmanager.R
import com.example.scriptmanager.data.model.RiskLevel
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.databinding.ItemScriptBinding
import com.example.scriptmanager.util.Formatters

class ScriptAdapter(
    private val onScriptClick: (ScriptItem) -> Unit,
    private val onEditClick: (ScriptItem) -> Unit,
    private val onTogglePin: (ScriptItem) -> Unit,
    private val onToggleTrust: (ScriptItem) -> Unit,
    private val onDeleteClick: (ScriptItem) -> Unit
) : ListAdapter<ScriptItem, ScriptAdapter.ScriptViewHolder>(DiffCallback) {

    var runningScriptId: String? = null
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ScriptViewHolder {
        val binding = ItemScriptBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ScriptViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ScriptViewHolder, position: Int) {
        val item = getItem(position)
        holder.bind(item, isRunning = item.id == runningScriptId)
    }

    inner class ScriptViewHolder(
        private val binding: ItemScriptBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ScriptItem, isRunning: Boolean) {
            val ctx = binding.root.context
            binding.tvScriptName.text = item.displayName
            binding.ivPinned.visibility = if (item.isPinned) View.VISIBLE else View.GONE

            val sizeText = Formatters.formatFileSize(item.sizeBytes)
            val linesText = ctx.getString(R.string.detail_lines_format, item.lineCount)
            val lastRunText = item.lastRunAtMillis?.let {
                ctx.getString(R.string.detail_last_run, Formatters.formatRelativeTime(it))
            } ?: ctx.getString(R.string.detail_never_run)
            binding.tvScriptMeta.text = "${item.category} • $sizeText • $linesText • $lastRunText"

            if (item.description.isNotBlank()) {
                binding.tvScriptDescription.visibility = View.VISIBLE
                binding.tvScriptDescription.text = item.description
            } else {
                binding.tvScriptDescription.visibility = View.GONE
            }

            // Trust badge
            if (item.isTrusted && !item.integrityMismatch) {
                binding.chipTrustStatus.text = ctx.getString(R.string.label_trusted)
                binding.chipTrustStatus.setChipBackgroundColorResource(R.color.status_success_container)
                binding.chipTrustStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_success))
                binding.chipTrustStatus.chipIcon = ContextCompat.getDrawable(ctx, R.drawable.ic_shield_check)
                binding.chipTrustStatus.chipIconTint = ColorStateList.valueOf(
                    ContextCompat.getColor(ctx, R.color.status_success)
                )
            } else {
                binding.chipTrustStatus.text = ctx.getString(R.string.label_untrusted)
                binding.chipTrustStatus.setChipBackgroundColorResource(R.color.status_warning_container)
                binding.chipTrustStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
                binding.chipTrustStatus.chipIcon = ContextCompat.getDrawable(ctx, R.drawable.ic_shield_alert)
                binding.chipTrustStatus.chipIconTint = ColorStateList.valueOf(
                    ContextCompat.getColor(ctx, R.color.status_warning)
                )
            }

            // Execution mode badge
            if (item.useRoot) {
                binding.chipExecMode.text = ctx.getString(R.string.label_root)
                binding.chipExecMode.setChipBackgroundColorResource(R.color.md_theme_errorContainer)
                binding.chipExecMode.setTextColor(ContextCompat.getColor(ctx, R.color.md_theme_error))
            } else {
                binding.chipExecMode.text = ctx.getString(R.string.label_shell)
                binding.chipExecMode.setChipBackgroundColorResource(R.color.md_theme_secondaryContainer)
                binding.chipExecMode.setTextColor(
                    ContextCompat.getColor(ctx, R.color.md_theme_onSecondaryContainer)
                )
            }

            // Risk badge (shown when MEDIUM or HIGH)
            when (item.riskLevel) {
                RiskLevel.HIGH -> {
                    binding.chipRiskLevel.visibility = View.VISIBLE
                    binding.chipRiskLevel.text = ctx.getString(R.string.label_risk_high)
                    binding.chipRiskLevel.setChipBackgroundColorResource(R.color.md_theme_errorContainer)
                    binding.chipRiskLevel.setTextColor(ContextCompat.getColor(ctx, R.color.md_theme_error))
                }
                RiskLevel.MEDIUM -> {
                    binding.chipRiskLevel.visibility = View.VISIBLE
                    binding.chipRiskLevel.text = ctx.getString(R.string.label_risk_medium)
                    binding.chipRiskLevel.setChipBackgroundColorResource(R.color.status_warning_container)
                    binding.chipRiskLevel.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
                }
                RiskLevel.LOW -> binding.chipRiskLevel.visibility = View.GONE
            }

            // Run status badge
            when {
                isRunning -> {
                    binding.chipRunStatus.visibility = View.VISIBLE
                    binding.chipRunStatus.text = ctx.getString(R.string.label_running)
                    binding.chipRunStatus.setChipBackgroundColorResource(R.color.status_info_container)
                    binding.chipRunStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_info))
                }
                item.wasStopped -> {
                    binding.chipRunStatus.visibility = View.VISIBLE
                    binding.chipRunStatus.text = ctx.getString(R.string.label_stopped)
                    binding.chipRunStatus.setChipBackgroundColorResource(R.color.status_warning_container)
                    binding.chipRunStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
                }
                item.lastExitCode != null -> {
                    binding.chipRunStatus.visibility = View.VISIBLE
                    val code = item.lastExitCode
                    if (code == 0) {
                        binding.chipRunStatus.text = ctx.getString(R.string.label_success, code)
                        binding.chipRunStatus.setChipBackgroundColorResource(R.color.status_success_container)
                        binding.chipRunStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_success))
                    } else {
                        binding.chipRunStatus.text = ctx.getString(R.string.label_failed, code)
                        binding.chipRunStatus.setChipBackgroundColorResource(R.color.md_theme_errorContainer)
                        binding.chipRunStatus.setTextColor(ContextCompat.getColor(ctx, R.color.md_theme_error))
                    }
                }
                else -> binding.chipRunStatus.visibility = View.GONE
            }

            binding.root.setOnClickListener { onScriptClick(item) }
            binding.btnMore.setOnClickListener { anchor ->
                PopupMenu(anchor.context, anchor).apply {
                    inflate(R.menu.menu_script_item)
                    menu.findItem(R.id.action_toggle_pin).title = if (item.isPinned) {
                        ctx.getString(R.string.action_unpin)
                    } else {
                        ctx.getString(R.string.action_pin)
                    }
                    menu.findItem(R.id.action_toggle_trust).title = if (item.isTrusted) {
                        ctx.getString(R.string.action_mark_untrusted)
                    } else {
                        ctx.getString(R.string.action_mark_trusted)
                    }
                    setOnMenuItemClickListener { menuItem ->
                        when (menuItem.itemId) {
                            R.id.action_open -> {
                                onScriptClick(item)
                                true
                            }
                            R.id.action_edit -> {
                                onEditClick(item)
                                true
                            }
                            R.id.action_toggle_pin -> {
                                onTogglePin(item)
                                true
                            }
                            R.id.action_toggle_trust -> {
                                onToggleTrust(item)
                                true
                            }
                            R.id.action_delete -> {
                                onDeleteClick(item)
                                true
                            }
                            else -> false
                        }
                    }
                    show()
                }
            }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<ScriptItem>() {
        override fun areItemsTheSame(oldItem: ScriptItem, newItem: ScriptItem): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: ScriptItem, newItem: ScriptItem): Boolean {
            return oldItem == newItem
        }
    }
}
