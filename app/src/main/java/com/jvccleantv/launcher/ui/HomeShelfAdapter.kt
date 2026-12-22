package com.jvccleantv.launcher.ui

import android.content.pm.PackageManager
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.data.AppIconCache
import com.jvccleantv.launcher.databinding.ItemHomeActionTileBinding
import com.jvccleantv.launcher.databinding.ItemHomeAppCardBinding
import com.jvccleantv.launcher.model.AppEntry
import com.jvccleantv.launcher.wallpaper.AdaptiveSurfaceStyle

/**
 * Elemento de una fila horizontal del dashboard principal (aplicación o tarjeta de acción).
 */
sealed class HomeShelfItem {
    abstract val stableId: String

    data class App(val entry: AppEntry) : HomeShelfItem() {
        override val stableId: String = "app:${entry.packageName}"
    }

    data class Action(
        val actionId: String,
        val label: String,
        @param:DrawableRes val iconRes: Int
    ) : HomeShelfItem() {
        override val stableId: String = "action:$actionId"
    }
}

/**
 * Adaptador liviano reutilizado por las filas horizontales «Tus favoritos» y «Aplicaciones recientes».
 * Obtiene iconos reales desde AppIconCache sin consultar PackageManager repetidamente.
 */
class HomeShelfAdapter(
    private val packageManager: PackageManager,
    private val iconCache: AppIconCache,
    private val onAppClick: (AppEntry) -> Unit,
    private val onToggleFavorite: (AppEntry) -> Unit,
    private val onActionClick: (String) -> Unit,
    private val onItemFocused: (HomeShelfItem) -> Unit
) : ListAdapter<HomeShelfItem, RecyclerView.ViewHolder>(DIFF) {

    var adaptiveTransparencyPercent: Int? = null
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).stableId.hashCode().toLong()

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is HomeShelfItem.App -> VIEW_TYPE_APP
            is HomeShelfItem.Action -> VIEW_TYPE_ACTION
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_APP -> AppCardViewHolder(ItemHomeAppCardBinding.inflate(inflater, parent, false))
            else -> ActionTileViewHolder(ItemHomeActionTileBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is HomeShelfItem.App -> (holder as AppCardViewHolder).bind(item)
            is HomeShelfItem.Action -> (holder as ActionTileViewHolder).bind(item)
        }
    }

    inner class AppCardViewHolder(
        private val binding: ItemHomeAppCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: HomeShelfItem.App? = null

        init {
            binding.homeAppCardRoot.setOnClickListener {
                boundItem?.entry?.let(onAppClick)
            }
            binding.homeAppCardRoot.setOnLongClickListener {
                boundItem?.entry?.let(onToggleFavorite)
                true
            }
            binding.homeAppCardRoot.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_UP && isFavoriteShortcutKey(keyCode)) {
                    boundItem?.entry?.let(onToggleFavorite)
                    true
                } else {
                    false
                }
            }
            binding.homeAppCardRoot.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    boundItem?.let(onItemFocused)
                }
            }
        }

        fun bind(item: HomeShelfItem.App) {
            boundItem = item
            val entry = item.entry
            binding.tvHomeAppLabel.text = entry.label
            binding.homeAppCardRoot.contentDescription = entry.label

            val transparency = adaptiveTransparencyPercent
            if (transparency != null) {
                binding.homeAppCardRoot.background = AdaptiveSurfaceStyle.buildAppCardSelector(
                    context = binding.root.context,
                    transparencyPercent = transparency,
                    isActionTile = false
                )
            } else {
                binding.homeAppCardRoot.setBackgroundResource(R.drawable.bg_home_app_card)
            }

            val icon = iconCache.get(entry.packageName)
                ?: iconCache.getOrLoad(packageManager, entry.packageName)
            if (icon != null) {
                binding.ivHomeAppIcon.setImageDrawable(icon)
            } else {
                binding.ivHomeAppIcon.setImageResource(R.drawable.ic_apps_grid)
            }
        }
    }

    inner class ActionTileViewHolder(
        private val binding: ItemHomeActionTileBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: HomeShelfItem.Action? = null

        init {
            binding.homeActionTileRoot.setOnClickListener {
                boundItem?.actionId?.let(onActionClick)
            }
            binding.homeActionTileRoot.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    boundItem?.let(onItemFocused)
                }
            }
        }

        fun bind(item: HomeShelfItem.Action) {
            boundItem = item
            binding.tvHomeActionLabel.text = item.label
            binding.homeActionTileRoot.contentDescription = item.label
            binding.ivHomeActionIcon.setImageResource(item.iconRes)

            val transparency = adaptiveTransparencyPercent
            if (transparency != null) {
                binding.homeActionTileRoot.background = AdaptiveSurfaceStyle.buildAppCardSelector(
                    context = binding.root.context,
                    transparencyPercent = transparency,
                    isActionTile = true
                )
            } else {
                binding.homeActionTileRoot.setBackgroundResource(R.drawable.bg_home_action_tile)
            }
        }
    }

    private fun isFavoriteShortcutKey(keyCode: Int): Boolean {
        return keyCode == KeyEvent.KEYCODE_MENU ||
            keyCode == KeyEvent.KEYCODE_INFO ||
            keyCode == KeyEvent.KEYCODE_BOOKMARK
    }

    private companion object {
        const val VIEW_TYPE_APP = 1
        const val VIEW_TYPE_ACTION = 2

        val DIFF = object : DiffUtil.ItemCallback<HomeShelfItem>() {
            override fun areItemsTheSame(oldItem: HomeShelfItem, newItem: HomeShelfItem): Boolean {
                return oldItem.stableId == newItem.stableId
            }

            override fun areContentsTheSame(oldItem: HomeShelfItem, newItem: HomeShelfItem): Boolean {
                return oldItem == newItem
            }
        }
    }
}
