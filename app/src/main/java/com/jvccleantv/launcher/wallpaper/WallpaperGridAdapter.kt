package com.jvccleantv.launcher.wallpaper

import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.databinding.ItemWallpaperThumbBinding
import java.util.concurrent.ExecutorService

/**
 * Cuadrícula DPAD de miniaturas 16:9 con carga perezosa en segundo plano y caché LruCache.
 */
class WallpaperGridAdapter(
    private val repository: WallpaperRepository,
    private val thumbExecutor: ExecutorService,
    private val onImageClick: (WallpaperImageItem) -> Unit,
    private val onImageFocused: (WallpaperImageItem) -> Unit
) : ListAdapter<WallpaperImageItem, WallpaperGridAdapter.ThumbViewHolder>(DIFF) {

    private val mainHandler = Handler(Looper.getMainLooper())

    var selectedId: String? = null
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).id.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ThumbViewHolder {
        val binding = ItemWallpaperThumbBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ThumbViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ThumbViewHolder, position: Int) {
        val item = getItem(position)
        holder.bind(item, item.id == selectedId)
    }

    inner class ThumbViewHolder(
        private val binding: ItemWallpaperThumbBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: WallpaperImageItem? = null

        init {
            binding.wallpaperThumbRoot.setOnClickListener {
                boundItem?.let(onImageClick)
            }
            binding.wallpaperThumbRoot.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    boundItem?.let(onImageFocused)
                }
            }
        }

        fun bind(item: WallpaperImageItem, isSelected: Boolean) {
            boundItem = item
            binding.wallpaperThumbRoot.isSelected = isSelected
            binding.tvThumbName.text = item.name
            binding.tvThumbSource.text = item.sourceLabel

            val cached = repository.thumbnailCache.get(item.id)
            if (cached != null && !cached.isRecycled) {
                binding.ivThumbImage.setImageBitmap(cached)
            } else {
                binding.ivThumbImage.setImageResource(R.drawable.ic_media)
                val requestedId = item.id
                thumbExecutor.execute {
                    val bmp = repository.loadThumbnail(item)
                    if (bmp != null && !bmp.isRecycled) {
                        mainHandler.post {
                            if (boundItem?.id == requestedId) {
                                binding.ivThumbImage.setImageBitmap(bmp)
                            }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<WallpaperImageItem>() {
            override fun areItemsTheSame(
                oldItem: WallpaperImageItem,
                newItem: WallpaperImageItem
            ): Boolean = oldItem.id == newItem.id

            override fun areContentsTheSame(
                oldItem: WallpaperImageItem,
                newItem: WallpaperImageItem
            ): Boolean = oldItem == newItem
        }
    }
}
