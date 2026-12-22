package com.jvccleantv.launcher.ui

import android.content.pm.PackageManager
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.data.AppIconCache
import com.jvccleantv.launcher.databinding.ItemFavoritePickerRowBinding
import com.jvccleantv.launcher.model.AppEntry

/**
 * Adaptador DPAD para el modal de selección de aplicaciones favoritas (+ Agregar).
 */
class FavoritesPickerAdapter(
    private val packageManager: PackageManager,
    private val iconCache: AppIconCache,
    private val isFavorite: (String) -> Boolean,
    private val onToggleFavorite: (AppEntry) -> Unit
) : ListAdapter<AppEntry, FavoritesPickerAdapter.PickerViewHolder>(DIFF) {

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).packageName.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PickerViewHolder {
        val binding = ItemFavoritePickerRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return PickerViewHolder(binding)
    }

    override fun onBindViewHolder(holder: PickerViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class PickerViewHolder(
        private val binding: ItemFavoritePickerRowBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundEntry: AppEntry? = null

        init {
            binding.pickerRowRoot.setOnClickListener {
                boundEntry?.let { entry ->
                    onToggleFavorite(entry)
                    binding.viewPickerCheck.isSelected = isFavorite(entry.packageName)
                }
            }
        }

        fun bind(entry: AppEntry) {
            boundEntry = entry
            binding.tvPickerAppName.text = entry.label
            binding.viewPickerCheck.isSelected = isFavorite(entry.packageName)

            val icon = iconCache.get(entry.packageName)
                ?: iconCache.getOrLoad(packageManager, entry.packageName)
            if (icon != null) {
                binding.ivPickerAppIcon.setImageDrawable(icon)
            } else {
                binding.ivPickerAppIcon.setImageResource(R.drawable.ic_apps_grid)
            }
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<AppEntry>() {
            override fun areItemsTheSame(oldItem: AppEntry, newItem: AppEntry): Boolean {
                return oldItem.packageName == newItem.packageName
            }

            override fun areContentsTheSame(oldItem: AppEntry, newItem: AppEntry): Boolean {
                return oldItem == newItem
            }
        }
    }
}
