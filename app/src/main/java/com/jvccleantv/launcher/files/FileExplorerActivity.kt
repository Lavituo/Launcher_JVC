package com.jvccleantv.launcher.files

import android.Manifest
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.apk.ApkInstaller
import com.jvccleantv.launcher.databinding.ActivityFileExplorerBinding
import com.jvccleantv.launcher.databinding.DialogConfirmDeleteBinding
import com.jvccleantv.launcher.databinding.DialogFileActionsBinding
import com.jvccleantv.launcher.databinding.DialogNewFolderBinding
import com.jvccleantv.launcher.storage.FileFormatters
import com.jvccleantv.launcher.storage.FileItem
import com.jvccleantv.launcher.storage.FileSortOrder
import com.jvccleantv.launcher.storage.PathSafetyGuard
import com.jvccleantv.launcher.storage.StorageAccessHelper
import com.jvccleantv.launcher.storage.StorageLocation
import com.jvccleantv.launcher.storage.StorageLocationType
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Módulo 1: Explorador de archivos adaptado a control remoto y pantalla 1280x720.
 * Soporta almacenamiento compartido, Descargas, USB montado y carpetas vinculadas por SAF.
 */
class FileExplorerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFileExplorerBinding
    private lateinit var repository: FileExplorerRepository
    private lateinit var locationAdapter: LocationAdapter
    private lateinit var fileListAdapter: FileListAdapter

    private val backgroundExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val navigationStack = ArrayDeque<FileExplorerRepository.FolderNode>()
    private var currentSortOrder: FileSortOrder = FileSortOrder.NAME_ASC
    private var currentItems: List<FileItem> = emptyList()
    private var locations: List<StorageLocation> = emptyList()
    private var activeDialog: Dialog? = null

    private val openDocumentTreeLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val treeUri: Uri? = data?.data
        if (result.resultCode == RESULT_OK && treeUri != null) {
            val saved = StorageAccessHelper.persistTreePermission(this, treeUri, data.flags)
            if (saved) {
                Toast.makeText(this, R.string.files_saf_linked, Toast.LENGTH_SHORT).show()
                refreshLocationsAndOpen(preferLocationId = "saf:$treeUri")
            } else {
                Toast.makeText(this, R.string.files_saf_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val requestLegacyReadLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        updateAccessBanner()
        reloadCurrentFolder()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFileExplorerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = FileExplorerRepository(applicationContext)

        configureFullscreenTvWindow()
        configureBackNavigation()
        configureTopActions()
        configureLists()

        val initialLocationId = intent.getStringExtra(EXTRA_INITIAL_LOCATION_ID)
        updateAccessBanner()
        refreshLocationsAndOpen(preferLocationId = initialLocationId ?: "downloads")
    }

    override fun onResume() {
        super.onResume()
        updateAccessBanner()
        if (navigationStack.isNotEmpty()) {
            reloadCurrentFolder()
        }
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

    private fun configureBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (navigationStack.size > 1) {
                        navigationStack.removeLast()
                        loadNode(navigationStack.last(), focusFirstItem = true)
                    } else {
                        finish()
                    }
                }
            }
        )
    }

    private fun configureTopActions() {
        binding.btnSort.setOnClickListener { cycleSortOrder() }
        binding.btnNewFolder.setOnClickListener { showCreateFolderDialog() }
        binding.btnLinkSaf.setOnClickListener { launchSafTreePicker() }
        binding.btnRefresh.setOnClickListener {
            refreshLocationsAndKeepCurrent()
        }
        binding.btnGrantStorageAccess.setOnClickListener { requestStorageAccess() }
    }

    private fun configureLists() {
        locationAdapter = LocationAdapter { location ->
            openLocationRoot(location, focusFileList = true)
        }
        binding.rvLocations.apply {
            layoutManager = LinearLayoutManager(this@FileExplorerActivity)
            adapter = locationAdapter
            itemAnimator = null
        }

        fileListAdapter = FileListAdapter(
            onItemClick = { item -> handleOpenItem(item) },
            onItemContextAction = { item -> showItemActionsDialog(item) },
            onItemFocused = { item -> renderSelectedDetail(item) }
        )
        binding.rvFiles.apply {
            layoutManager = LinearLayoutManager(this@FileExplorerActivity)
            adapter = fileListAdapter
            itemAnimator = null
        }
    }

    private fun updateAccessBanner() {
        val hasAccess = StorageAccessHelper.hasAllFilesAccess()
        binding.permissionBanner.visibility = if (hasAccess) View.GONE else View.VISIBLE
    }

    private fun requestStorageAccess() {
        if (StorageAccessHelper.hasAllFilesAccess()) {
            updateAccessBanner()
            reloadCurrentFolder()
            return
        }
        val intent = StorageAccessHelper.buildAllFilesAccessIntent(this)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            requestLegacyReadLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun launchSafTreePicker() {
        if (!StorageAccessHelper.isDocumentTreePickerAvailable(this)) {
            Toast.makeText(this, R.string.files_saf_unavailable, Toast.LENGTH_LONG).show()
            if (!StorageAccessHelper.hasAllFilesAccess()) {
                requestStorageAccess()
            }
            return
        }
        try {
            openDocumentTreeLauncher.launch(StorageAccessHelper.buildDocumentTreeIntent())
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.files_saf_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshLocationsAndOpen(preferLocationId: String?) {
        locations = StorageAccessHelper.getAvailableLocations(this)
        locationAdapter.submitList(locations)

        val chosen = locations.firstOrNull { it.id == preferLocationId }
            ?: locations.firstOrNull { it.type == StorageLocationType.DOWNLOADS }
            ?: locations.firstOrNull()

        if (chosen != null) {
            openLocationRoot(chosen, focusFileList = false)
        } else {
            binding.tvFilesState.setText(R.string.files_empty)
            binding.tvFilesState.visibility = View.VISIBLE
        }
    }

    private fun refreshLocationsAndKeepCurrent() {
        locations = StorageAccessHelper.getAvailableLocations(this)
        locationAdapter.submitList(locations)
        reloadCurrentFolder()
    }

    private fun openLocationRoot(location: StorageLocation, focusFileList: Boolean) {
        locationAdapter.activeLocationId = location.id
        navigationStack.clear()

        val rootNode = if (location.treeUri != null) {
            val docId = DocumentsContract.getTreeDocumentId(location.treeUri)
            FileExplorerRepository.FolderNode(
                displayTitle = location.label,
                breadcrumb = location.label,
                treeUri = location.treeUri,
                documentId = docId
            )
        } else {
            FileExplorerRepository.FolderNode(
                displayTitle = location.label,
                breadcrumb = location.label,
                directory = location.directory
            )
        }

        navigationStack.addLast(rootNode)
        loadNode(rootNode, focusFirstItem = focusFileList)
    }

    private fun reloadCurrentFolder() {
        val current = navigationStack.lastOrNull() ?: return
        loadNode(current, focusFirstItem = false)
    }

    private fun loadNode(node: FileExplorerRepository.FolderNode, focusFirstItem: Boolean) {
        binding.tvBreadcrumb.text = node.breadcrumb
        binding.tvFilesState.setText(R.string.files_loading)
        binding.tvFilesState.visibility = View.VISIBLE

        val sort = currentSortOrder
        backgroundExecutor.execute {
            val loaded = repository.listFolder(node, sort)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                currentItems = loaded
                fileListAdapter.submitList(loaded)

                if (loaded.isEmpty()) {
                    binding.tvFilesState.setText(R.string.files_empty)
                    binding.tvFilesState.visibility = View.VISIBLE
                    binding.tvSelectedDetail.text = ""
                } else {
                    binding.tvFilesState.visibility = View.GONE
                    renderSelectedDetail(loaded.first())
                    if (focusFirstItem) {
                        focusFirstFileRow()
                    }
                }
            }
        }
    }

    private fun focusFirstFileRow() {
        binding.rvFiles.post {
            if (isFinishing || isDestroyed) return@post
            binding.rvFiles.scrollToPosition(0)
            val view = binding.rvFiles.findViewHolderForAdapterPosition(0)?.itemView
            if (view != null) {
                view.requestFocus()
            } else {
                binding.rvLocations.requestFocus()
            }
        }
    }

    private fun handleOpenItem(item: FileItem) {
        if (item.isDirectory) {
            val parent = navigationStack.lastOrNull() ?: return
            val nextBreadcrumb = "${parent.breadcrumb} / ${item.name}"
            val childNode = if (item.parentTreeUri != null && item.documentId != null) {
                FileExplorerRepository.FolderNode(
                    displayTitle = item.name,
                    breadcrumb = nextBreadcrumb,
                    treeUri = item.parentTreeUri,
                    documentId = item.documentId
                )
            } else {
                val dir = item.file ?: return
                if (!PathSafetyGuard.isSafeUserDirectory(dir)) return
                FileExplorerRepository.FolderNode(
                    displayTitle = item.name,
                    breadcrumb = nextBreadcrumb,
                    directory = dir
                )
            }
            navigationStack.addLast(childNode)
            loadNode(childNode, focusFirstItem = true)
            return
        }

        if (item.isApk) {
            ApkInstaller.requestInstall(this, item.file, item.documentUri)
            return
        }

        openFileWithExternalApp(item)
    }

    private fun openFileWithExternalApp(item: FileItem) {
        val uri = when {
            item.documentUri != null -> item.documentUri
            item.file != null -> StorageAccessHelper.getFileContentUri(this, item.file)
            else -> null
        }

        if (uri == null) {
            Toast.makeText(this, R.string.files_open_error, Toast.LENGTH_SHORT).show()
            return
        }

        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        try {
            startActivity(viewIntent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.files_no_viewer, Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(this, R.string.files_open_error, Toast.LENGTH_SHORT).show()
        }
    }

    private fun cycleSortOrder() {
        currentSortOrder = when (currentSortOrder) {
            FileSortOrder.NAME_ASC -> FileSortOrder.SIZE_DESC
            FileSortOrder.SIZE_DESC -> FileSortOrder.DATE_DESC
            FileSortOrder.DATE_DESC -> FileSortOrder.NAME_ASC
        }
        binding.tvSortLabel.setText(
            when (currentSortOrder) {
                FileSortOrder.NAME_ASC -> R.string.files_btn_sort_name
                FileSortOrder.SIZE_DESC -> R.string.files_btn_sort_size
                FileSortOrder.DATE_DESC -> R.string.files_btn_sort_date
            }
        )
        val resorted = repository.sortItems(currentItems, currentSortOrder)
        currentItems = resorted
        fileListAdapter.submitList(resorted)
    }

    private fun showCreateFolderDialog() {
        val parent = navigationStack.lastOrNull() ?: return
        activeDialog?.dismiss()

        val dialog = Dialog(this, R.style.Theme_JvcCleanTv_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dialogBinding = DialogNewFolderBinding.inflate(layoutInflater)
        dialog.setContentView(dialogBinding.root)

        // Anclar el diálogo en la parte superior para que el teclado de Android TV nunca tape los botones
        dialog.window?.apply {
            setLayout(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            attributes = attributes.apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = (28 * resources.displayMetrics.density).toInt()
            }
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        }

        fun submitCreateFolder() {
            val name = dialogBinding.etFolderName.text?.toString().orEmpty().trim()
            if (!PathSafetyGuard.isValidFolderName(name)) {
                Toast.makeText(this, R.string.files_folder_invalid_name, Toast.LENGTH_SHORT).show()
                return
            }
            dialog.dismiss()
            backgroundExecutor.execute {
                val created = repository.createSubfolder(parent, name)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    Toast.makeText(
                        this,
                        if (created) R.string.files_folder_created else R.string.files_folder_create_error,
                        Toast.LENGTH_SHORT
                    ).show()
                    if (created) reloadCurrentFolder()
                }
            }
        }

        dialogBinding.btnNewFolderCancel.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnNewFolderCreate.setOnClickListener { submitCreateFolder() }
        dialogBinding.etFolderName.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                val imm = getSystemService(InputMethodManager::class.java)
                imm?.hideSoftInputFromWindow(v.windowToken, 0)
                dialogBinding.btnNewFolderCreate.requestFocus()
                true
            } else {
                false
            }
        }
        dialog.setOnShowListener { dialogBinding.etFolderName.requestFocus() }
        dialog.setOnDismissListener { activeDialog = null }
        activeDialog = dialog
        dialog.show()
    }

    private fun showItemActionsDialog(item: FileItem) {
        activeDialog?.dismiss()

        val dialog = Dialog(this, R.style.Theme_JvcCleanTv_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dialogBinding = DialogFileActionsBinding.inflate(layoutInflater)
        dialog.setContentView(dialogBinding.root)

        dialogBinding.tvActionItemName.text = item.name
        dialogBinding.tvActionItemMeta.text = formatItemSummary(item)
        dialogBinding.btnFileActionOpen.setText(
            if (item.isApk) R.string.files_action_install_apk else R.string.files_action_open
        )

        dialogBinding.btnFileActionOpen.setOnClickListener {
            dialog.dismiss()
            handleOpenItem(item)
        }
        dialogBinding.btnFileActionDelete.setOnClickListener {
            dialog.dismiss()
            showDeleteConfirmationDialog(item)
        }
        dialogBinding.btnFileActionCancel.setOnClickListener { dialog.dismiss() }

        dialog.setOnShowListener { dialogBinding.btnFileActionOpen.requestFocus() }
        dialog.setOnDismissListener { activeDialog = null }
        activeDialog = dialog
        dialog.show()
    }

    private fun showDeleteConfirmationDialog(item: FileItem) {
        activeDialog?.dismiss()

        val dialog = Dialog(this, R.style.Theme_JvcCleanTv_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dialogBinding = DialogConfirmDeleteBinding.inflate(layoutInflater)
        dialog.setContentView(dialogBinding.root)

        dialogBinding.tvConfirmTitle.setText(R.string.files_confirm_delete_title)
        dialogBinding.tvConfirmBody.text = if (item.isDirectory) {
            getString(R.string.files_confirm_delete_folder_body, item.name)
        } else {
            getString(
                R.string.files_confirm_delete_body,
                item.name,
                FileFormatters.formatBytes(item.sizeBytes)
            )
        }

        dialogBinding.btnConfirmCancel.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnConfirmDelete.setOnClickListener {
            dialog.dismiss()
            backgroundExecutor.execute {
                val deleted = repository.deleteItem(item)
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    Toast.makeText(
                        this,
                        if (deleted) R.string.files_deleted_ok else R.string.files_delete_error,
                        Toast.LENGTH_SHORT
                    ).show()
                    if (deleted) reloadCurrentFolder()
                }
            }
        }

        // Seguridad: el foco por defecto en confirmaciones destructivas siempre va a Cancelar
        dialog.setOnShowListener { dialogBinding.btnConfirmCancel.requestFocus() }
        dialog.setOnDismissListener { activeDialog = null }
        activeDialog = dialog
        dialog.show()
    }

    private fun renderSelectedDetail(item: FileItem) {
        binding.tvSelectedDetail.text = "${item.name}  ·  ${formatItemSummary(item)}"
    }

    private fun formatItemSummary(item: FileItem): String {
        val typeText = if (item.isDirectory) {
            getString(R.string.files_type_folder)
        } else if (item.extension.isNotEmpty()) {
            item.extension.uppercase(Locale.ROOT)
        } else {
            "ARCHIVO"
        }
        val sizeText = if (item.isDirectory) "--" else FileFormatters.formatBytes(item.sizeBytes)
        val dateText = FileFormatters.formatDate(item.lastModifiedMs)
        return getString(R.string.files_detail_format, typeText, sizeText, dateText)
    }

    companion object {
        const val EXTRA_INITIAL_LOCATION_ID = "extra_initial_location_id"
    }
}
