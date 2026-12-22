package com.jvccleantv.launcher.storage

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.jvccleantv.launcher.databinding.ItemCleanupFileBinding

/**
 * Adaptador con selección múltiple por DPAD (OK alterna selección) para limpieza manual.
 */
class CleanupFileAdapter(
    private val isSelected: (String) -> Boolean,
    private val onToggleSelect: (StorageRepository.CleanupCandidate) -> Unit
) : ListAdapter<StorageRepository.CleanupCandidate, CleanupFileAdapter.CleanupViewHolder>(DIFF) {

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).id.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CleanupViewHolder {
        val binding = ItemCleanupFileBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return CleanupViewHolder(binding)
    }

    override fun onBindViewHolder(holder: CleanupViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class CleanupViewHolder(
        private val binding: ItemCleanupFileBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: StorageRepository.CleanupCandidate? = null

        init {
            binding.cleanupRowRoot.setOnClickListener {
                boundItem?.let { item ->
                    onToggleSelect(item)
                    binding.viewCheckbox.isSelected = isSelected(item.id)
                }
            }
        }

        fun bind(item: StorageRepository.CleanupCandidate) {
            boundItem = item
            val selected = isSelected(item.id)
            binding.viewCheckbox.isSelected = selected
            binding.tvCleanupName.text = item.name
            binding.tvCleanupMeta.text =
                "${item.folderLabel}  ·  ${FileFormatters.formatDate(item.lastModifiedMs)}"
            binding.tvCleanupSize.text = FileFormatters.formatBytes(item.sizeBytes)
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<StorageRepository.CleanupCandidate>() {
            override fun areItemsTheSame(
                oldItem: StorageRepository.CleanupCandidate,
                newItem: StorageRepository.CleanupCandidate
            ): Boolean = oldItem.id == newItem.id

            override fun areContentsTheSame(
                oldItem: StorageRepository.CleanupCandidate,
                newItem: StorageRepository.CleanupCandidate
            ): Boolean = oldItem == newItem
        }
    }
}
