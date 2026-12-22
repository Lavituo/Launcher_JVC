package com.jvccleantv.launcher.ui

import android.content.pm.PackageManager
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.data.AppIconCache
import com.jvccleantv.launcher.databinding.ItemAppTileBinding
import com.jvccleantv.launcher.model.AppEntry
import com.jvccleantv.launcher.wallpaper.AdaptiveSurfaceStyle

/**
 * Adaptador para la cuadrícula principal de aplicaciones instaladas (5 columnas en 720p).
 * Recicla vistas eficientemente y obtiene los iconos reales desde AppIconCache.
 */
class AppGridAdapter(
    private val packageManager: PackageManager,
    private val iconCache: AppIconCache,
    private val onAppClick: (AppEntry) -> Unit,
    private val onToggleFavorite: (AppEntry) -> Unit,
    private val onAppFocused: (AppEntry) -> Unit
) : ListAdapter<AppEntry, AppGridAdapter.AppTileViewHolder>(DIFF_CALLBACK) {

    var adaptiveTransparencyPercent: Int? = null
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long {
        return getItem(position).packageName.hashCode().toLong()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppTileViewHolder {
        val binding = ItemAppTileBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return AppTileViewHolder(binding)
    }

    override fun onBindViewHolder(holder: AppTileViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class AppTileViewHolder(
        private val binding: ItemAppTileBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundEntry: AppEntry? = null

        init {
            binding.appTileRoot.setOnClickListener {
                boundEntry?.let(onAppClick)
            }
            binding.appTileRoot.setOnLongClickListener {
                boundEntry?.let(onToggleFavorite)
                true
            }
            binding.appTileRoot.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_UP && isFavoriteShortcutKey(keyCode)) {
                    boundEntry?.let(onToggleFavorite)
                    true
                } else {
                    false
                }
            }
            binding.appTileRoot.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    boundEntry?.let(onAppFocused)
                }
            }
        }

        fun bind(entry: AppEntry) {
            boundEntry = entry
            binding.tvAppLabel.text = entry.label
            binding.appTileRoot.contentDescription = entry.label
            binding.ivFavoriteBadge.visibility = if (entry.isFavorite) View.VISIBLE else View.GONE

            val transparency = adaptiveTransparencyPercent
            if (transparency != null) {
                binding.appTileRoot.background = AdaptiveSurfaceStyle.buildAppCardSelector(
                    context = binding.root.context,
                    transparencyPercent = transparency,
                    isActionTile = false
                )
            } else {
                binding.appTileRoot.setBackgroundResource(R.drawable.bg_app_tile)
            }

            val icon = iconCache.get(entry.packageName)
                ?: iconCache.getOrLoad(packageManager, entry.packageName)
            if (icon != null) {
                binding.ivAppIcon.setImageDrawable(icon)
            } else {
                binding.ivAppIcon.setImageResource(R.drawable.ic_apps_grid)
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
