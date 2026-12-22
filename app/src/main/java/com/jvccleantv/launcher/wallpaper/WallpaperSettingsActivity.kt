package com.jvccleantv.launcher.wallpaper

import android.content.ActivityNotFoundException
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.Outline
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.GridLayoutManager
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.data.CustomizationPreferences
import com.jvccleantv.launcher.data.LauncherCustomizationConfig
import com.jvccleantv.launcher.databinding.ActivityWallpaperSettingsBinding
import com.jvccleantv.launcher.storage.StorageAccessHelper
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Pantalla de selección de fondos de pantalla (almacenamiento TV, USB y SAF) con vista previa
 * en tiempo real y controles DPAD para transparencia de paneles y oscurecimiento del fondo.
 */
class WallpaperSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWallpaperSettingsBinding
    private lateinit var repository: WallpaperRepository
    private lateinit var customizationPreferences: CustomizationPreferences
    private lateinit var gridAdapter: WallpaperGridAdapter

    private val backgroundExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var selectedFile: File? = null
    private var selectedUri: Uri? = null
    private var selectedSourceId: String? = null
    private var previewBitmap: Bitmap? = null

    private var transparencyPercent: Int = LauncherCustomizationConfig.DEFAULT_PANEL_TRANSPARENCY
    private var darknessPercent: Int = LauncherCustomizationConfig.DEFAULT_SCRIM_DARKNESS

    private val systemImagePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val uri = data?.data
        if (result.resultCode == RESULT_OK && uri != null) {
            repository.persistUriReadPermission(uri, data.flags)
            selectedFile = null
            selectedUri = uri
            selectedSourceId = uri.toString()
            gridAdapter.selectedId = null
            binding.tvPreviewSourceName.text = uri.lastPathSegment ?: getString(R.string.wallpaper_btn_system_picker)
            loadPreviewAsync(file = null, uri = uri)
            binding.btnWallpaperApply.requestFocus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWallpaperSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = WallpaperRepository(applicationContext)
        customizationPreferences = CustomizationPreferences(this)

        val currentConfig = customizationPreferences.loadConfig()
        transparencyPercent = currentConfig.panelTransparencyPercent
        darknessPercent = currentConfig.scrimDarknessPercent

        configureFullscreenTvWindow()
        configurePreviewFrameClipping()
        configureActions()
        configureGallery()

        renderPermissionBanner()
        loadInitialPreview(currentConfig)
        renderLivePreviewOverlays()
        scanImagesAsync()
    }

    override fun onResume() {
        super.onResume()
        renderPermissionBanner()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            repository.clearThumbnailCache()
        }
    }

    override fun onDestroy() {
        repository.clearThumbnailCache()
        previewBitmap = null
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

    private fun configurePreviewFrameClipping() {
        val radiusPx = 10f * resources.displayMetrics.density
        binding.previewFrame.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        binding.previewFrame.clipToOutline = true
    }

    private fun configureActions() {
        binding.btnWallpaperSystemPicker.setOnClickListener {
            if (!repository.isSystemImagePickerAvailable()) {
                Toast.makeText(this, R.string.wallpaper_picker_unavailable, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            try {
                systemImagePickerLauncher.launch(repository.buildSystemImagePickerIntent())
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.wallpaper_picker_unavailable, Toast.LENGTH_LONG).show()
            }
        }

        binding.btnWallpaperRefresh.setOnClickListener { scanImagesAsync() }

        binding.btnWallpaperRestore.setOnClickListener {
            backgroundExecutor.execute {
                repository.restoreDefaultTheme()
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    selectedFile = null
                    selectedUri = null
                    selectedSourceId = null
                    gridAdapter.selectedId = null
                    transparencyPercent = LauncherCustomizationConfig.DEFAULT_PANEL_TRANSPARENCY
                    darknessPercent = LauncherCustomizationConfig.DEFAULT_SCRIM_DARKNESS
                    binding.ivPreviewWallpaper.setImageResource(R.drawable.bg_hero_default)
                    binding.tvPreviewSourceName.setText(R.string.wallpaper_preview_default_label)
                    renderLivePreviewOverlays()
                    Toast.makeText(this, R.string.wallpaper_restored_ok, Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.btnWallpaperGrantStorage.setOnClickListener {
            try {
                startActivity(StorageAccessHelper.buildAllFilesAccessIntent(this))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.feedback_intent_unavailable, Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnTransparencyMinus.setOnClickListener {
            transparencyPercent = (transparencyPercent - TRANSPARENCY_STEP).coerceAtLeast(
                LauncherCustomizationConfig.MIN_PANEL_TRANSPARENCY
            )
            renderLivePreviewOverlays()
        }
        binding.btnTransparencyPlus.setOnClickListener {
            transparencyPercent = (transparencyPercent + TRANSPARENCY_STEP).coerceAtMost(
                LauncherCustomizationConfig.MAX_PANEL_TRANSPARENCY
            )
            renderLivePreviewOverlays()
        }

        binding.btnDarknessMinus.setOnClickListener {
            darknessPercent = (darknessPercent - DARKNESS_STEP).coerceAtLeast(
                LauncherCustomizationConfig.MIN_SCRIM_DARKNESS
            )
            renderLivePreviewOverlays()
        }
        binding.btnDarknessPlus.setOnClickListener {
            darknessPercent = (darknessPercent + DARKNESS_STEP).coerceAtMost(
                LauncherCustomizationConfig.MAX_SCRIM_DARKNESS
            )
            renderLivePreviewOverlays()
        }

        binding.btnWallpaperApply.setOnClickListener { applySelectedWallpaperAsync() }
    }

    private fun configureGallery() {
        gridAdapter = WallpaperGridAdapter(
            repository = repository,
            thumbExecutor = backgroundExecutor,
            onImageClick = { item ->
                selectImageForPreview(item)
                binding.btnWallpaperApply.requestFocus()
            },
            onImageFocused = { item ->
                selectImageForPreview(item)
            }
        )

        binding.rvWallpapers.apply {
            layoutManager = GridLayoutManager(this@WallpaperSettingsActivity, GALLERY_COLUMNS)
            adapter = gridAdapter
            itemAnimator = null
        }
    }

    private fun renderPermissionBanner() {
        val hasAccess = StorageAccessHelper.hasAllFilesAccess()
        binding.wallpaperStorageBanner.visibility = if (hasAccess) View.GONE else View.VISIBLE
    }

    private fun loadInitialPreview(config: LauncherCustomizationConfig) {
        if (!config.hasCustomWallpaper) {
            binding.ivPreviewWallpaper.setImageResource(R.drawable.bg_hero_default)
            binding.tvPreviewSourceName.setText(R.string.wallpaper_preview_default_label)
            return
        }

        binding.tvPreviewSourceName.text = config.wallpaperSource?.substringAfterLast('/')
            ?: getString(R.string.wallpaper_title)

        backgroundExecutor.execute {
            val active = repository.loadActiveWallpaperBitmap()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (active != null && !active.isRecycled) {
                    binding.ivPreviewWallpaper.setImageBitmap(active)
                } else {
                    binding.ivPreviewWallpaper.setImageResource(R.drawable.bg_hero_default)
                }
            }
        }
    }

    private fun scanImagesAsync() {
        binding.tvWallpaperState.setText(R.string.wallpaper_loading)
        binding.tvWallpaperState.visibility = View.VISIBLE

        backgroundExecutor.execute {
            val images = repository.scanAccessibleImages()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                binding.tvWallpaperCount.text = getString(R.string.wallpaper_count_format, images.size)
                gridAdapter.submitList(images)

                if (images.isEmpty()) {
                    binding.tvWallpaperState.setText(R.string.wallpaper_empty)
                    binding.tvWallpaperState.visibility = View.VISIBLE
                    if (binding.wallpaperStorageBanner.visibility == View.VISIBLE) {
                        binding.btnWallpaperGrantStorage.requestFocus()
                    } else {
                        binding.btnWallpaperRefresh.requestFocus()
                    }
                } else {
                    binding.tvWallpaperState.visibility = View.GONE
                    binding.rvWallpapers.post {
                        binding.rvWallpapers.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                    }
                }
            }
        }
    }

    private fun selectImageForPreview(item: WallpaperImageItem) {
        if (selectedSourceId == item.id) return
        selectedFile = item.file
        selectedUri = item.uri
        selectedSourceId = item.id
        gridAdapter.selectedId = item.id
        binding.tvPreviewSourceName.text = item.name
        loadPreviewAsync(item.file, item.uri)
    }

    private fun loadPreviewAsync(file: File?, uri: Uri?) {
        backgroundExecutor.execute {
            val bmp = repository.loadPreviewBitmap(file, uri)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (bmp != null && !bmp.isRecycled) {
                    previewBitmap = bmp
                    binding.ivPreviewWallpaper.setImageBitmap(bmp)
                }
            }
        }
    }

    private fun renderLivePreviewOverlays() {
        binding.tvTransparencyValue.text = getString(R.string.wallpaper_percent_value, transparencyPercent)
        binding.tvDarknessValue.text = getString(R.string.wallpaper_percent_value, darknessPercent)

        binding.viewPreviewScrim.alpha = darknessPercent / 100f
        binding.previewHeroBox.background =
            AdaptiveSurfaceStyle.buildHeroGlassDrawable(this, transparencyPercent)
        binding.previewCard1.background =
            AdaptiveSurfaceStyle.buildFocusedPreviewCardDrawable(this, transparencyPercent)
        binding.previewCard2.background =
            AdaptiveSurfaceStyle.buildPanelDrawable(this, transparencyPercent, cornerRadiusDp = 10f)
        binding.previewInfoBox.background =
            AdaptiveSurfaceStyle.buildPanelDrawable(this, transparencyPercent, cornerRadiusDp = 10f)
    }

    private fun applySelectedWallpaperAsync() {
        val fileToApply = selectedFile
        val uriToApply = selectedUri
        val sourceId = selectedSourceId
        val transparency = transparencyPercent
        val darkness = darknessPercent

        binding.btnWallpaperApply.isEnabled = false
        backgroundExecutor.execute {
            val ok = repository.applyWallpaper(
                file = fileToApply,
                uri = uriToApply,
                sourceIdentifier = sourceId,
                panelTransparencyPercent = transparency,
                scrimDarknessPercent = darkness
            )
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                binding.btnWallpaperApply.isEnabled = true
                if (ok) {
                    Toast.makeText(this, R.string.wallpaper_applied_ok, Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    Toast.makeText(this, R.string.wallpaper_apply_error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private companion object {
        const val GALLERY_COLUMNS = 3
        const val TRANSPARENCY_STEP = 10
        const val DARKNESS_STEP = 5
    }
}
