package com.jvccleantv.launcher.apk

import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.databinding.ItemApkRowBinding
import com.jvccleantv.launcher.storage.FileFormatters
import java.util.concurrent.ExecutorService

/**
 * Adaptador de archivos APK con carga perezosa y en caché de iconos (no carga todos a la vez).
 */
class ApkListAdapter(
    private val repository: ApkRepository,
    private val iconExecutor: ExecutorService,
    private val onApkClick: (ApkItem) -> Unit,
    private val onApkFocused: (ApkItem) -> Unit
) : ListAdapter<ApkItem, ApkListAdapter.ApkViewHolder>(DIFF) {

    private val mainHandler = Handler(Looper.getMainLooper())

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).id.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ApkViewHolder {
        val binding = ItemApkRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ApkViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ApkViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ApkViewHolder(
        private val binding: ItemApkRowBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: ApkItem? = null

        init {
            binding.apkRowRoot.setOnClickListener {
                boundItem?.let(onApkClick)
            }
            binding.apkRowRoot.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    boundItem?.let(onApkFocused)
                }
            }
        }

        fun bind(item: ApkItem) {
            boundItem = item
            binding.tvApkTitle.text = item.appName ?: item.fileName
            binding.tvApkSubtitle.text = buildString {
                append(item.packageName ?: item.fileName)
                if (!item.versionName.isNullOrBlank()) {
                    append("  ·  v")
                    append(item.versionName)
                }
            }
            binding.tvApkSize.text = FileFormatters.formatBytes(item.sizeBytes)
            binding.tvApkDate.text = FileFormatters.formatDate(item.lastModifiedMs)

            binding.viewApkStatusDot.setBackgroundResource(
                if (item.isValidApk && item.isCompatibleWithDevice) {
                    R.drawable.dot_status_active
                } else {
                    R.drawable.dot_status_standby
                }
            )

            val cached = repository.iconCache.get(item.id)
            if (cached != null) {
                binding.ivApkIcon.setImageDrawable(cached)
            } else {
                binding.ivApkIcon.setImageResource(R.drawable.ic_apk)
                if (item.file != null && item.isValidApk) {
                    val requestedId = item.id
                    iconExecutor.execute {
                        val icon = repository.loadApkIcon(item)
                        if (icon != null) {
                            mainHandler.post {
                                if (boundItem?.id == requestedId) {
                                    binding.ivApkIcon.setImageDrawable(icon)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<ApkItem>() {
            override fun areItemsTheSame(oldItem: ApkItem, newItem: ApkItem): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: ApkItem, newItem: ApkItem): Boolean {
                return oldItem == newItem
            }
        }
    }
}
