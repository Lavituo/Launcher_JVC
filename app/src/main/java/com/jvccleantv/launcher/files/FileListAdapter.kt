package com.jvccleantv.launcher.files

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.databinding.ItemFileRowBinding
import com.jvccleantv.launcher.storage.FileFormatters
import com.jvccleantv.launcher.storage.FileItem
import java.util.Locale

/**
 * Adaptador de filas para el panel principal del Explorador de archivos.
 * Soporta navegación DPAD, apertura con OK y menú contextual con Mantener OK / MENÚ / INFO.
 */
class FileListAdapter(
    private val onItemClick: (FileItem) -> Unit,
    private val onItemContextAction: (FileItem) -> Unit,
    private val onItemFocused: (FileItem) -> Unit
) : ListAdapter<FileItem, FileListAdapter.FileViewHolder>(DIFF) {

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).id.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FileViewHolder {
        val binding = ItemFileRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return FileViewHolder(binding)
    }

    override fun onBindViewHolder(holder: FileViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class FileViewHolder(
        private val binding: ItemFileRowBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: FileItem? = null

        init {
            binding.fileRowRoot.setOnClickListener {
                boundItem?.let(onItemClick)
            }
            binding.fileRowRoot.setOnLongClickListener {
                boundItem?.let(onItemContextAction)
                true
            }
            binding.fileRowRoot.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_UP && isContextKey(keyCode)) {
                    boundItem?.let(onItemContextAction)
                    true
                } else {
                    false
                }
            }
            binding.fileRowRoot.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    boundItem?.let(onItemFocused)
                }
            }
        }

        fun bind(item: FileItem) {
            boundItem = item
            binding.tvFileName.text = item.name
            binding.ivFileIcon.setImageResource(resolveIcon(item))

            if (item.isDirectory) {
                binding.tvFileExt.setText(R.string.files_type_folder)
                binding.tvFileSize.text = "--"
            } else {
                binding.tvFileExt.text = if (item.extension.isNotEmpty()) {
                    item.extension.uppercase(Locale.ROOT)
                } else {
                    "ARCHIVO"
                }
                binding.tvFileSize.text = FileFormatters.formatBytes(item.sizeBytes)
            }
            binding.tvFileDate.text = FileFormatters.formatDate(item.lastModifiedMs)
        }

        private fun resolveIcon(item: FileItem): Int {
            if (item.isDirectory) return R.drawable.ic_folder
            if (item.isApk) return R.drawable.ic_apk
            val mime = item.mimeType
            if (mime.startsWith("video/") || mime.startsWith("audio/") || mime.startsWith("image/")) {
                return R.drawable.ic_media
            }
            return R.drawable.ic_file_generic
        }

        private fun isContextKey(keyCode: Int): Boolean {
            return keyCode == KeyEvent.KEYCODE_MENU ||
                keyCode == KeyEvent.KEYCODE_INFO ||
                keyCode == KeyEvent.KEYCODE_BOOKMARK
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<FileItem>() {
            override fun areItemsTheSame(oldItem: FileItem, newItem: FileItem): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: FileItem, newItem: FileItem): Boolean {
                return oldItem == newItem
            }
        }
    }
}
