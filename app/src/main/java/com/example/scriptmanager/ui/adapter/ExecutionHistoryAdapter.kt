package com.example.scriptmanager.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.scriptmanager.R
import com.example.scriptmanager.data.model.ExecutionRecord
import com.example.scriptmanager.databinding.ItemHistoryRecordBinding
import com.example.scriptmanager.util.Formatters

class ExecutionHistoryAdapter(
    private val onRecordClick: (ExecutionRecord) -> Unit
) : ListAdapter<ExecutionRecord, ExecutionHistoryAdapter.HistoryViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
        val binding = ItemHistoryRecordBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return HistoryViewHolder(binding)
    }

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class HistoryViewHolder(
        private val binding: ItemHistoryRecordBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(record: ExecutionRecord) {
            val ctx = binding.root.context
            binding.tvRecordTime.text = Formatters.formatTimestamp(record.startedAtMillis)

            when {
                record.timedOut -> {
                    binding.chipRecordStatus.text = ctx.getString(R.string.label_timed_out)
                    binding.chipRecordStatus.setChipBackgroundColorResource(R.color.status_warning_container)
                    binding.chipRecordStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
                }
                record.wasStopped -> {
                    binding.chipRecordStatus.text = ctx.getString(R.string.label_stopped)
                    binding.chipRecordStatus.setChipBackgroundColorResource(R.color.status_warning_container)
                    binding.chipRecordStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
                }
                record.exitCode == 0 -> {
                    binding.chipRecordStatus.text = ctx.getString(R.string.label_success, record.exitCode)
                    binding.chipRecordStatus.setChipBackgroundColorResource(R.color.status_success_container)
                    binding.chipRecordStatus.setTextColor(ContextCompat.getColor(ctx, R.color.status_success))
                }
                else -> {
                    binding.chipRecordStatus.text = ctx.getString(R.string.label_failed, record.exitCode)
                    binding.chipRecordStatus.setChipBackgroundColorResource(R.color.md_theme_errorContainer)
                    binding.chipRecordStatus.setTextColor(ContextCompat.getColor(ctx, R.color.md_theme_error))
                }
            }

            val modeLabel = if (record.asRoot) ctx.getString(R.string.label_root) else ctx.getString(R.string.label_shell)
            val meta = buildString {
                append(modeLabel)
                append(" • ")
                append(Formatters.formatDuration(record.durationMillis))
                if (record.args.isNotBlank()) {
                    append(" • Args: ")
                    append(record.args)
                }
            }
            binding.tvRecordMeta.text = meta

            if (record.logPreview.isNotBlank()) {
                binding.tvRecordSnippet.visibility = View.VISIBLE
                binding.tvRecordSnippet.text = record.logPreview.lineSequence().take(4).joinToString("\n")
            } else {
                binding.tvRecordSnippet.visibility = View.GONE
            }

            binding.root.setOnClickListener { onRecordClick(record) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<ExecutionRecord>() {
        override fun areItemsTheSame(oldItem: ExecutionRecord, newItem: ExecutionRecord): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: ExecutionRecord, newItem: ExecutionRecord): Boolean {
            return oldItem == newItem
        }
    }
}
