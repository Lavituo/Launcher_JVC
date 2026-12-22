package com.jvccleantv.launcher.files

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.databinding.ItemStorageLocationBinding
import com.jvccleantv.launcher.storage.StorageLocation
import com.jvccleantv.launcher.storage.StorageLocationType

/**
 * Adaptador del panel lateral de ubicaciones del Explorador de archivos.
 */
class LocationAdapter(
    private val onLocationClick: (StorageLocation) -> Unit
) : ListAdapter<StorageLocation, LocationAdapter.LocationViewHolder>(DIFF) {

    var activeLocationId: String? = null
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).id.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LocationViewHolder {
        val binding = ItemStorageLocationBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return LocationViewHolder(binding)
    }

    override fun onBindViewHolder(holder: LocationViewHolder, position: Int) {
        val item = getItem(position)
        holder.bind(item, item.id == activeLocationId)
    }

    inner class LocationViewHolder(
        private val binding: ItemStorageLocationBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: StorageLocation? = null

        init {
            binding.locationRowRoot.setOnClickListener {
                boundItem?.let(onLocationClick)
            }
        }

        fun bind(location: StorageLocation, isActive: Boolean) {
            boundItem = location
            binding.locationRowRoot.isSelected = isActive
            binding.tvLocationName.text = location.label
            binding.tvLocationSubtitle.text = location.subtitle
            binding.ivLocationIcon.setImageResource(
                when (location.type) {
                    StorageLocationType.DOWNLOADS -> R.drawable.ic_downloads
                    StorageLocationType.SHARED_ROOT -> R.drawable.ic_storage
                    StorageLocationType.USB_DRIVE -> R.drawable.ic_usb
                    StorageLocationType.SAF_TREE -> R.drawable.ic_folder
                }
            )
        }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<StorageLocation>() {
            override fun areItemsTheSame(oldItem: StorageLocation, newItem: StorageLocation): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: StorageLocation, newItem: StorageLocation): Boolean {
                return oldItem == newItem
            }
        }
    }
}
