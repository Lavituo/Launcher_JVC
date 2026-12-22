package com.jvccleantv.launcher.apk

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Build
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
import com.jvccleantv.launcher.databinding.ActivityApkManagerBinding
import com.jvccleantv.launcher.databinding.DialogConfirmDeleteBinding
import com.jvccleantv.launcher.files.FileExplorerActivity
import com.jvccleantv.launcher.storage.FileFormatters
import com.jvccleantv.launcher.storage.StorageAccessHelper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Módulo 2: Administrador de archivos APK descargados para Android TV 11.
 * Inspecciona metadatos antes de instalar y delega siempre en el instalador oficial de Android.
 */
class ApkManagerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityApkManagerBinding
    private lateinit var repository: ApkRepository
    private lateinit var apkAdapter: ApkListAdapter

    private val backgroundExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var selectedApk: ApkItem? = null
    private var activeDialog: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityApkManagerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = ApkRepository(applicationContext)

        configureFullscreenTvWindow()
        configureActions()
        configureRecyclerView()

        renderPermissionStates()
        scanApksAsync()
    }

    override fun onResume() {
        super.onResume()
        renderPermissionStates()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            repository.clearCaches()
        }
    }

    override fun onDestroy() {
        activeDialog?.dismiss()
        activeDialog = null
        repository.clearCaches()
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

    private fun configureActions() {
        binding.btnApkRefresh.setOnClickListener { scanApksAsync() }
        binding.btnApkInstallPermission.setOnClickListener {
            ApkInstaller.showPermissionExplanationDialog(this)
        }
        binding.btnApkOpenExplorer.setOnClickListener {
            startActivity(Intent(this, FileExplorerActivity::class.java))
        }
        binding.btnApkGrantStorage.setOnClickListener {
            try {
                startActivity(StorageAccessHelper.buildAllFilesAccessIntent(this))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.feedback_intent_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnApkInstall.setOnClickListener {
            val item = selectedApk ?: return@setOnClickListener
            if (!item.isValidApk) {
                Toast.makeText(this, R.string.apk_status_invalid, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!item.isCompatibleWithDevice) {
                Toast.makeText(
                    this,
                    getString(
                        R.string.apk_status_incompatible_sdk,
                        item.minSdkVersion ?: 0,
                        Build.VERSION.SDK_INT
                    ),
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            ApkInstaller.requestInstall(this, item.file, item.documentUri)
        }
        binding.btnApkDelete.setOnClickListener {
            selectedApk?.let { showDeleteConfirmation(it) }
        }
    }

    private fun configureRecyclerView() {
        apkAdapter = ApkListAdapter(
            repository = repository,
            iconExecutor = backgroundExecutor,
            onApkClick = { item ->
                renderDetail(item)
                binding.btnApkInstall.post { binding.btnApkInstall.requestFocus() }
            },
            onApkFocused = { item -> renderDetail(item) }
        )

        binding.rvApks.apply {
            layoutManager = LinearLayoutManager(this@ApkManagerActivity)
            adapter = apkAdapter
            itemAnimator = null
        }
    }

    private fun renderPermissionStates() {
        val canInstall = ApkInstaller.canRequestPackageInstalls(this)
        binding.viewApkPermDot.setBackgroundResource(
            if (canInstall) R.drawable.dot_status_active else R.drawable.dot_status_standby
        )
        binding.tvApkPermLabel.setText(
            if (canInstall) R.string.apk_btn_permission_ok else R.string.apk_btn_permission_needed
        )

        val hasStorage = StorageAccessHelper.hasAllFilesAccess()
        binding.apkStorageBanner.visibility = if (hasStorage) View.GONE else View.VISIBLE
    }

    private fun scanApksAsync() {
        binding.tvApkState.setText(R.string.apk_loading)
        binding.tvApkState.visibility = View.VISIBLE

        backgroundExecutor.execute {
            val apks = repository.scanAccessibleApks()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                binding.tvApkCount.text = getString(R.string.apk_count_format, apks.size)
                apkAdapter.submitList(apks)

                if (apks.isEmpty()) {
                    binding.tvApkState.setText(R.string.apk_empty)
                    binding.tvApkState.visibility = View.VISIBLE
                    clearDetail()
                    if (binding.apkStorageBanner.visibility == View.VISIBLE) {
                        binding.btnApkGrantStorage.requestFocus()
                    } else {
                        binding.btnApkRefresh.requestFocus()
                    }
                } else {
                    binding.tvApkState.visibility = View.GONE
                    renderDetail(apks.first())
                    binding.rvApks.post {
                        binding.rvApks.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                    }
                }
            }
        }
    }

    private fun renderDetail(item: ApkItem) {
        selectedApk = item
        binding.tvDetailTitle.text = item.appName ?: item.fileName
        binding.tvDetailCompatibility.visibility = View.VISIBLE

        when {
            !item.isValidApk -> {
                binding.tvDetailCompatibility.setText(R.string.apk_status_invalid)
                binding.tvDetailCompatibility.setTextColor(getColor(R.color.danger_text))
            }
            !item.isCompatibleWithDevice -> {
                binding.tvDetailCompatibility.text = getString(
                    R.string.apk_status_incompatible_sdk,
                    item.minSdkVersion ?: 0,
                    Build.VERSION.SDK_INT
                )
                binding.tvDetailCompatibility.setTextColor(getColor(R.color.danger_text))
            }
            else -> {
                binding.tvDetailCompatibility.setText(R.string.apk_status_valid)
                binding.tvDetailCompatibility.setTextColor(getColor(R.color.status_active))
            }
        }

        val versionText = when {
            !item.versionName.isNullOrBlank() && item.versionCode != null ->
                "${item.versionName} (${item.versionCode})"
            !item.versionName.isNullOrBlank() -> item.versionName
            else -> "--"
        }

        binding.tvDetailMeta.text = buildString {
            append(getString(R.string.apk_field_package)).append(": ")
            append(item.packageName ?: "--").append('\n')
            append(getString(R.string.apk_field_version)).append(": ")
            append(versionText).append('\n')
            append(getString(R.string.apk_field_size)).append(": ")
            append(FileFormatters.formatBytes(item.sizeBytes)).append('\n')
            append(getString(R.string.apk_field_date)).append(": ")
            append(FileFormatters.formatDate(item.lastModifiedMs)).append('\n')
            append(getString(R.string.apk_field_location)).append(": ")
            append(item.displayLocation)
        }

        binding.btnApkInstall.visibility = View.VISIBLE
        binding.btnApkDelete.visibility = View.VISIBLE
    }

    private fun clearDetail() {
        selectedApk = null
        binding.tvDetailTitle.setText(R.string.apk_detail_select_prompt)
        binding.tvDetailCompatibility.visibility = View.GONE
        binding.tvDetailMeta.text = ""
        binding.btnApkInstall.visibility = View.GONE
        binding.btnApkDelete.visibility = View.GONE
    }

    private fun showDeleteConfirmation(item: ApkItem) {
        activeDialog?.dismiss()

        val dialog = Dialog(this, R.style.Theme_JvcCleanTv_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dialogBinding = DialogConfirmDeleteBinding.inflate(layoutInflater)
        dialog.setContentView(dialogBinding.root)

        dialogBinding.tvConfirmTitle.setText(R.string.files_confirm_delete_title)
        dialogBinding.tvConfirmBody.text = getString(
            R.string.apk_delete_confirm_body,
            item.fileName,
            FileFormatters.formatBytes(item.sizeBytes)
        )

        dialogBinding.btnConfirmCancel.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnConfirmDelete.setOnClickListener {
            dialog.dismiss()
            backgroundExecutor.execute {
                val deleted = repository.deleteApkFile(item)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    Toast.makeText(
                        this,
                        if (deleted) R.string.apk_deleted_ok else R.string.apk_delete_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                    if (deleted) scanApksAsync()
                }
            }
        }
        dialog.setOnShowListener { dialogBinding.btnConfirmCancel.requestFocus() }
        dialog.setOnDismissListener { activeDialog = null }
        activeDialog = dialog
        dialog.show()
    }
}
