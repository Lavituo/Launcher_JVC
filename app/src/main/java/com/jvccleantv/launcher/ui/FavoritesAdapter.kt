package com.jvccleantv.launcher.ui

import android.content.pm.PackageManager
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.data.AppIconCache
import com.jvccleantv.launcher.databinding.ItemFavoriteAppBinding
import com.jvccleantv.launcher.model.AppEntry

/**
 * Adaptador horizontal para la banda de acceso rápido a aplicaciones favoritas.
 */
class FavoritesAdapter(
    private val packageManager: PackageManager,
    private val iconCache: AppIconCache,
    private val onAppClick: (AppEntry) -> Unit,
    private val onToggleFavorite: (AppEntry) -> Unit,
    private val onAppFocused: (AppEntry) -> Unit
) : ListAdapter<AppEntry, FavoritesAdapter.FavoriteViewHolder>(DIFF_CALLBACK) {

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long {
        return getItem(position).packageName.hashCode().toLong()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FavoriteViewHolder {
        val binding = ItemFavoriteAppBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return FavoriteViewHolder(binding)
    }

    override fun onBindViewHolder(holder: FavoriteViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class FavoriteViewHolder(
        private val binding: ItemFavoriteAppBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundEntry: AppEntry? = null

        init {
            binding.favCardRoot.setOnClickListener {
                boundEntry?.let(onAppClick)
            }
            binding.favCardRoot.setOnLongClickListener {
                boundEntry?.let(onToggleFavorite)
                true
            }
            binding.favCardRoot.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_UP && isFavoriteShortcutKey(keyCode)) {
                    boundEntry?.let(onToggleFavorite)
                    true
                } else {
                    false
                }
            }
            binding.favCardRoot.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    boundEntry?.let(onAppFocused)
                }
            }
        }

        fun bind(entry: AppEntry) {
            boundEntry = entry
            binding.tvFavLabel.text = entry.label
            binding.favCardRoot.contentDescription = entry.label

            val icon = iconCache.get(entry.packageName)
                ?: iconCache.getOrLoad(packageManager, entry.packageName)
            if (icon != null) {
                binding.ivFavIcon.setImageDrawable(icon)
            } else {
                binding.ivFavIcon.setImageResource(R.drawable.ic_apps_grid)
            }
        }
    }

    private fun isFavoriteShortcutKey(keyCode: Int): Boolean {
        return keyCode == KeyEvent.KEYCODE_MENU ||
            keyCode == KeyEvent.KEYCODE_INFO ||
            keyCode == KeyEvent.KEYCODE_BOOKMARK
    }

    private companion object {
        val DIFF_CALLBACK = object : DiffUtil.ItemCallback<AppEntry>() {
            override fun areItemsTheSame(oldItem: AppEntry, newItem: AppEntry): Boolean {
                return oldItem.packageName == newItem.packageName
            }

            override fun areContentsTheSame(oldItem: AppEntry, newItem: AppEntry): Boolean {
                return oldItem == newItem
            }
        }
    }
}
