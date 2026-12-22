package com.jvccleantv.launcher.storage

import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.Window
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.apk.ApkManagerActivity
import com.jvccleantv.launcher.databinding.ActivityStorageBinding
import com.jvccleantv.launcher.databinding.DialogConfirmDeleteBinding
import com.jvccleantv.launcher.files.FileExplorerActivity
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Módulo 3: Diagnóstico visual del almacenamiento (StatFs) y limpieza manual selectiva.
 * Nunca borra archivos sin selección y confirmación explícita del usuario.
 */
class StorageActivity : AppCompatActivity() {

    private enum class CleanupTab { LARGE, APKS, OLD }

    private lateinit var binding: ActivityStorageBinding
    private lateinit var repository: StorageRepository
    private lateinit var cleanupAdapter: CleanupFileAdapter

    private val backgroundExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeTab: CleanupTab = CleanupTab.LARGE
    private var snapshot: StorageRepository.CleanupSnapshot? = null
    private val selectedFiles = LinkedHashMap<String, StorageRepository.CleanupCandidate>()
    private var activeDialog: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityStorageBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = StorageRepository(applicationContext)

        configureFullscreenTvWindow()
        configureTopActions()
        configureCleanupSection()

        refreshAllAsync()
        binding.tabLargeFiles.post { binding.tabLargeFiles.requestFocus() }
    }

    override fun onResume() {
        super.onResume()
        refreshStorageStatsAsync()
    }

    override fun onDestroy() {
        activeDialog?.dismiss()
        activeDialog = null
        mainHandler.removeCallbacksAndMessages(null)
        backgroundExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun configureFullscreenTvWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, true)
        WindowInsetsControllerCompat(window, binding.root).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun configureTopActions() {
        binding.btnStorageOpenDownloads.setOnClickListener {
            val intent = Intent(this, FileExplorerActivity::class.java).apply {
                putExtra(FileExplorerActivity.EXTRA_INITIAL_LOCATION_ID, "downloads")
            }
            startActivity(intent)
        }
        binding.btnStorageOpenApks.setOnClickListener {
            startActivity(Intent(this, ApkManagerActivity::class.java))
        }
        binding.btnStorageRefresh.setOnClickListener { refreshAllAsync() }
    }

    private fun configureCleanupSection() {
        cleanupAdapter = CleanupFileAdapter(
            isSelected = { id -> selectedFiles.containsKey(id) },
            onToggleSelect = { item -> toggleSelection(item) }
        )

        binding.rvCleanupFiles.apply {
            layoutManager = LinearLayoutManager(this@StorageActivity)
            adapter = cleanupAdapter
            itemAnimator = null
        }

        binding.tabLargeFiles.setOnClickListener { selectTab(CleanupTab.LARGE) }
        binding.tabApkFiles.setOnClickListener { selectTab(CleanupTab.APKS) }
        binding.tabOldFiles.setOnClickListener { selectTab(CleanupTab.OLD) }

        binding.btnClearSelection.setOnClickListener {
            if (selectedFiles.isNotEmpty()) {
                selectedFiles.clear()
                updateSelectionSummary()
                cleanupAdapter.notifyDataSetChanged()
            }
        }
        binding.btnDeleteSelected.setOnClickListener {
            if (selectedFiles.isNotEmpty()) {
                showBatchDeleteConfirmation()
            }
        }

        updateTabVisualState()
        updateSelectionSummary()
    }

    private fun refreshAllAsync() {
        binding.tvCleanupState.setText(R.string.storage_cleanup_loading)
        binding.tvCleanupState.visibility = View.VISIBLE

        backgroundExecutor.execute {
            val overview = repository.readStorageOverview()
            val candidates = repository.scanCleanupCandidates()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                renderStorageOverview(overview)
                snapshot = candidates
                pruneSelectionAgainstSnapshot(candidates)
                renderActiveCleanupList()
            }
        }
    }

    private fun refreshStorageStatsAsync() {
        backgroundExecutor.execute {
            val overview = repository.readStorageOverview()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                renderStorageOverview(overview)
            }
        }
    }

    private fun renderStorageOverview(overview: StorageRepository.StorageOverview) {
        val internal = overview.internal
        binding.progressInternalStorage.progress = internal.usedPercent
        binding.tvInternalPercent.text = getString(R.string.storage_percent_format, internal.usedPercent)
        binding.tvInternalTotal.text = FileFormatters.formatBytes(internal.totalBytes)
        binding.tvInternalUsed.text = FileFormatters.formatBytes(internal.usedBytes)
        binding.tvInternalFree.text = FileFormatters.formatBytes(internal.freeBytes)

        if (overview.usbVolumes.isEmpty()) {
            binding.tvUsbSummary.setText(R.string.storage_usb_none)
        } else {
            binding.tvUsbSummary.text = overview.usbVolumes.joinToString("\n") { usb ->
                "${usb.label}: ${FileFormatters.formatBytes(usb.freeBytes)} libres de " +
                    "${FileFormatters.formatBytes(usb.totalBytes)} (${usb.usedPercent}% en uso)"
            }
        }
    }

    private fun selectTab(tab: CleanupTab) {
        activeTab = tab
        updateTabVisualState()
        renderActiveCleanupList()
    }

    private fun updateTabVisualState() {
        binding.tabLargeFiles.isSelected = activeTab == CleanupTab.LARGE
        binding.tabApkFiles.isSelected = activeTab == CleanupTab.APKS
        binding.tabOldFiles.isSelected = activeTab == CleanupTab.OLD
    }

    private fun renderActiveCleanupList() {
        val snap = snapshot ?: return
        val items = when (activeTab) {
            CleanupTab.LARGE -> snap.largeFiles
            CleanupTab.APKS -> snap.apkFiles
            CleanupTab.OLD -> snap.oldFiles
        }

        cleanupAdapter.submitList(items)
        if (items.isEmpty()) {
            binding.tvCleanupState.setText(R.string.storage_cleanup_empty)
            binding.tvCleanupState.visibility = View.VISIBLE
        } else {
            binding.tvCleanupState.visibility = View.GONE
        }
        updateSelectionSummary()
    }

    private fun toggleSelection(item: StorageRepository.CleanupCandidate) {
        if (selectedFiles.containsKey(item.id)) {
            selectedFiles.remove(item.id)
        } else {
            selectedFiles[item.id] = item
        }
        updateSelectionSummary()
    }

    private fun pruneSelectionAgainstSnapshot(snap: StorageRepository.CleanupSnapshot) {
        val validIds = HashSet<String>()
        snap.largeFiles.forEach { validIds.add(it.id) }
        snap.apkFiles.forEach { validIds.add(it.id) }
        snap.oldFiles.forEach { validIds.add(it.id) }
        selectedFiles.keys.retainAll(validIds)
    }

    private fun updateSelectionSummary() {
        val count = selectedFiles.size
        if (count == 0) {
            binding.tvSelectedSummary.setText(R.string.storage_selected_summary_none)
            binding.btnDeleteSelected.alpha = 0.45f
            binding.btnClearSelection.alpha = 0.45f
        } else {
            val totalBytes = selectedFiles.values.sumOf { it.sizeBytes }
            binding.tvSelectedSummary.text = getString(
                R.string.storage_selected_summary_format,
                count,
                FileFormatters.formatBytes(totalBytes)
            )
            binding.btnDeleteSelected.alpha = 1.0f
            binding.btnClearSelection.alpha = 1.0f
        }
    }

    private fun showBatchDeleteConfirmation() {
        val toDelete = selectedFiles.values.toList()
        if (toDelete.isEmpty()) return

        activeDialog?.dismiss()
        val totalBytes = toDelete.sumOf { it.sizeBytes }

        val dialog = Dialog(this, R.style.Theme_JvcCleanTv_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dialogBinding = DialogConfirmDeleteBinding.inflate(layoutInflater)
        dialog.setContentView(dialogBinding.root)

        dialogBinding.tvConfirmTitle.setText(R.string.files_confirm_delete_title)
        dialogBinding.tvConfirmBody.text = getString(
            R.string.storage_confirm_batch_body,
            toDelete.size,
            FileFormatters.formatBytes(totalBytes)
        )

        dialogBinding.btnConfirmCancel.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnConfirmDelete.setOnClickListener {
            dialog.dismiss()
            backgroundExecutor.execute {
                val result = repository.deleteSelectedFiles(toDelete)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    selectedFiles.clear()
                    val msg = if (result.deletedCount == result.requestedCount) {
                        getString(
                            R.string.storage_batch_deleted_format,
                            result.deletedCount,
                            FileFormatters.formatBytes(result.freedBytes)
                        )
                    } else {
                        getString(
                            R.string.storage_batch_partial_format,
                            result.deletedCount,
                            result.requestedCount
                        )
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    refreshAllAsync()
                }
            }
        }

        // Seguridad: foco inicial en Cancelar
        dialog.setOnShowListener { dialogBinding.btnConfirmCancel.requestFocus() }
        dialog.setOnDismissListener { activeDialog = null }
        activeDialog = dialog
        dialog.show()
    }
}
