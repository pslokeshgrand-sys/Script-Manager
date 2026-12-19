package com.example.scriptmanager.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.scriptmanager.R
import com.example.scriptmanager.data.model.FilePermissionInfo
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.databinding.ItemPermissionScriptBinding

data class ScriptPermissionRow(
    val script: ScriptItem,
    val appFileInfo: FilePermissionInfo?,
    val deployedFileInfo: FilePermissionInfo?
)

class PermissionAdapter(
    private val onDeployClick: (ScriptItem) -> Unit,
    private val onSetModeClick: (ScriptItem, String) -> Unit,
    private val onResetClick: (ScriptItem) -> Unit,
    private val onCleanupTmpClick: (ScriptItem) -> Unit
) : ListAdapter<ScriptPermissionRow, PermissionAdapter.PermViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PermViewHolder {
        val binding = ItemPermissionScriptBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return PermViewHolder(binding)
    }

    override fun onBindViewHolder(holder: PermViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class PermViewHolder(
        private val binding: ItemPermissionScriptBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(row: ScriptPermissionRow) {
            val ctx = binding.root.context
            val script = row.script
            binding.tvPermScriptName.text = script.displayName

            val activeMode = row.deployedFileInfo?.takeIf { it.exists }?.octalMode
                ?: row.appFileInfo?.octalMode?.takeIf { it.isNotBlank() }
                ?: script.permissionMode
            binding.chipPermMode.text = activeMode

            if (activeMode == "700") {
                binding.chipPermMode.setChipBackgroundColorResource(R.color.status_success_container)
                binding.chipPermMode.setTextColor(ContextCompat.getColor(ctx, R.color.status_success))
            } else {
                binding.chipPermMode.setChipBackgroundColorResource(R.color.status_warning_container)
                binding.chipPermMode.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
            }

            val appInfo = row.appFileInfo
            val appText = if (appInfo != null && appInfo.exists) {
                "App: ${appInfo.displayPermission} • Owner: ${appInfo.ownerGroup}\n${appInfo.path}"
            } else {
                "App: ${script.permissionMode} • ${script.storedFileName}"
            }
            binding.tvAppFileDetails.text = appText

            val dep = row.deployedFileInfo
            val hasDeployed = !script.deployedPath.isNullOrBlank()
            if (hasDeployed) {
                binding.btnDeployTmp.text = ctx.getString(R.string.action_resync_tmp)
                binding.btnRemoveTmp.visibility = View.VISIBLE
                binding.tvDeployedDetails.text = if (dep != null && dep.exists) {
                    "Deployed: ${dep.displayPermission} • Owner: ${dep.ownerGroup}\n${dep.path}"
                } else {
                    "Deployed path (not found on disk / needs root):\n${script.deployedPath}"
                }
            } else {
                binding.btnDeployTmp.text = ctx.getString(R.string.action_copy_to_tmp)
                binding.btnRemoveTmp.visibility = View.GONE
                binding.tvDeployedDetails.text = ctx.getString(R.string.permissions_not_deployed)
            }

            binding.btnDeployTmp.setOnClickListener { onDeployClick(script) }
            binding.btnSet700.setOnClickListener { onSetModeClick(script, "700") }
            binding.btnSet755.setOnClickListener { onSetModeClick(script, "755") }
            binding.btnResetPerm.setOnClickListener { onResetClick(script) }
            binding.btnRemoveTmp.setOnClickListener { onCleanupTmpClick(script) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<ScriptPermissionRow>() {
        override fun areItemsTheSame(oldItem: ScriptPermissionRow, newItem: ScriptPermissionRow): Boolean {
            return oldItem.script.id == newItem.script.id
        }

        override fun areContentsTheSame(oldItem: ScriptPermissionRow, newItem: ScriptPermissionRow): Boolean {
            return oldItem == newItem
        }
    }
}
