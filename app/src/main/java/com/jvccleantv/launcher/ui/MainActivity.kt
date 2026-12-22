package com.jvccleantv.launcher.ui

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Outline
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.apk.ApkManagerActivity
import com.jvccleantv.launcher.data.AppRepository
import com.jvccleantv.launcher.data.CustomizationPreferences
import com.jvccleantv.launcher.data.LauncherCustomizationConfig
import com.jvccleantv.launcher.data.LauncherPreferences
import com.jvccleantv.launcher.data.RecentAppsStore
import com.jvccleantv.launcher.databinding.ActivityMainBinding
import com.jvccleantv.launcher.databinding.DialogDiagnosticsBinding
import com.jvccleantv.launcher.databinding.DialogFavoritesPickerBinding
import com.jvccleantv.launcher.databinding.DialogSettingsHubBinding
import com.jvccleantv.launcher.files.FileExplorerActivity
import com.jvccleantv.launcher.model.AppEntry
import com.jvccleantv.launcher.storage.StorageActivity
import com.jvccleantv.launcher.system.LauncherDiagnostics
import com.jvccleantv.launcher.wallpaper.AdaptiveSurfaceStyle
import com.jvccleantv.launcher.wallpaper.WallpaperRepository
import com.jvccleantv.launcher.wallpaper.WallpaperSettingsActivity
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Activity principal de JVC Clean TV (Fase 4).
 * Dashboard premium oscuro con acentos dorados optimizado para Android TV 11 (1280x720, ARMv7, 1.5 GB RAM):
 * barra superior DPAD, banner panorámico local, fila de favoritos con +Agregar, aplicaciones recientes,
 * panel lateral con información real del hardware y accesos rápidos a los módulos de Fase 3.
 */
class MainActivity : AppCompatActivity() {

    private enum class HomeTab { HOME, FAVORITES, ALL_APPS }

    private lateinit var binding: ActivityMainBinding
    private lateinit var preferences: LauncherPreferences
    private lateinit var recentAppsStore: RecentAppsStore
    private lateinit var customizationPreferences: CustomizationPreferences
    private lateinit var appRepository: AppRepository
    private lateinit var wallpaperRepository: WallpaperRepository

    private lateinit var favoritesShelfAdapter: HomeShelfAdapter
    private lateinit var recentsShelfAdapter: HomeShelfAdapter
    private lateinit var appGridAdapter: AppGridAdapter

    private val backgroundExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeTab: HomeTab = HomeTab.HOME
    private var cachedApps: List<AppEntry> = emptyList()
    private var lastLeanbackCount: Int = 0
    private var lastStandardCount: Int = 0
    private var hasAssignedInitialFocus: Boolean = false
    private var isPackageReceiverRegistered: Boolean = false
    private var lastFocusedAnchor: FocusAnchor = FocusAnchor.FAVORITES_FIRST
    private var activeDialog: Dialog? = null

    private enum class FocusAnchor {
        FAVORITES_FIRST,
        RECENTS_FIRST,
        ALL_APPS_FIRST,
        NAV_FILES,
        NAV_SETTINGS,
        QUICK_FILES,
        QUICK_DOWNLOADS,
        QUICK_CLEAN
    }

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val changedPackage = intent?.data?.schemeSpecificPart
            if (!changedPackage.isNullOrEmpty()) {
                appRepository.iconCache.evict(changedPackage)
            }
            loadCatalogAsync(showDoneToast = false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferences = LauncherPreferences(this)
        preferences.markInitialized()
        recentAppsStore = RecentAppsStore(this)
        customizationPreferences = CustomizationPreferences(this)
        appRepository = AppRepository(applicationContext)
        wallpaperRepository = WallpaperRepository(applicationContext)

        configureFullscreenTvWindow()
        configureHeroBannerClipping()
        configureBackNavigation()
        configureTopNavigation()
        configureDashboardActions()
        configureRecyclerViews()
        applyCustomizationConfig(customizationPreferences.loadConfig())
        registerPackageChangeReceiver()

        updateActiveTabVisuals()
        applyAdaptiveWallpaperAsync()
        loadSystemInfoAsync()
        loadCatalogAsync(showDoneToast = false)
    }

    override fun onResume() {
        super.onResume()
        applyAdaptiveWallpaperAsync()
        loadSystemInfoAsync()
        if (cachedApps.isNotEmpty()) {
            renderShelvesAndGrid()
            restoreFocusIfNeeded()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            appRepository.iconCache.clear()
            WallpaperRepository.clearActiveWallpaperCache()
        }
    }

    override fun onDestroy() {
        activeDialog?.dismiss()
        activeDialog = null
        unregisterPackageChangeReceiver()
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

    private fun configureHeroBannerClipping() {
        val radiusPx = 14f * resources.displayMetrics.density
        binding.heroBannerContainer.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        binding.heroBannerContainer.clipToOutline = true
    }

    private fun configureBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (activeTab == HomeTab.ALL_APPS) {
                        switchToTab(HomeTab.HOME, focusContent = true)
                    } else {
                        focusFavoritesFirst()
                    }
                }
            }
        )
    }

    private fun configureTopNavigation() {
        binding.navHome.setOnClickListener {
            switchToTab(HomeTab.HOME, focusContent = true)
        }
        binding.navFavorites.setOnClickListener {
            switchToTab(HomeTab.FAVORITES, focusContent = true)
        }
        binding.navApps.setOnClickListener {
            switchToTab(HomeTab.ALL_APPS, focusContent = true)
        }
        binding.navFiles.setOnClickListener {
            lastFocusedAnchor = FocusAnchor.NAV_FILES
            startActivity(Intent(this, FileExplorerActivity::class.java))
        }
        binding.navSettings.setOnClickListener {
            lastFocusedAnchor = FocusAnchor.NAV_SETTINGS
            showSettingsHubDialog()
        }

        val navItems = listOf(
            binding.navHome to getString(R.string.nav_home),
            binding.navFavorites to getString(R.string.nav_favorites),
            binding.navApps to getString(R.string.nav_apps),
            binding.navFiles to getString(R.string.nav_files),
            binding.navSettings to getString(R.string.nav_settings)
        )
        navItems.forEach { (view, label) ->
            view.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    binding.tvFooterHint.setText(R.string.footer_hint_topbar)
                    binding.tvFocusIndicator.text = label
                }
            }
        }
    }

    private fun configureDashboardActions() {
        binding.btnViewAllApps.setOnClickListener {
            switchToTab(HomeTab.ALL_APPS, focusContent = true)
        }
        binding.btnViewAllApps.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                binding.tvFocusIndicator.setText(R.string.home_all_apps_title)
            }
        }

        binding.btnClearRecents.setOnClickListener {
            recentAppsStore.clearHistory()
            renderShelvesAndGrid()
            Toast.makeText(this, R.string.home_recents_cleared, Toast.LENGTH_SHORT).show()
            focusRecentsFirst()
        }
        binding.btnClearRecents.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                binding.tvFocusIndicator.setText(R.string.home_link_clear_recents)
            }
        }

        binding.btnQuickAccessFiles.setOnClickListener {
            lastFocusedAnchor = FocusAnchor.QUICK_FILES
            startActivity(Intent(this, FileExplorerActivity::class.java))
        }
        binding.btnQuickAccessDownloads.setOnClickListener {
            lastFocusedAnchor = FocusAnchor.QUICK_DOWNLOADS
            val intent = Intent(this, FileExplorerActivity::class.java).apply {
                putExtra(FileExplorerActivity.EXTRA_INITIAL_LOCATION_ID, "downloads")
            }
            startActivity(intent)
        }
        binding.btnQuickAccessClean.setOnClickListener {
            lastFocusedAnchor = FocusAnchor.QUICK_CLEAN
            startActivity(Intent(this, StorageActivity::class.java))
        }

        val quickItems = listOf(
            binding.btnQuickAccessFiles to getString(R.string.quick_access_files),
            binding.btnQuickAccessDownloads to getString(R.string.quick_access_downloads),
            binding.btnQuickAccessClean to getString(R.string.quick_access_clean)
        )
        quickItems.forEach { (view, label) ->
            view.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    binding.tvFooterHint.setText(R.string.footer_hint_default)
                    binding.tvFocusIndicator.text = label
                }
            }
        }
    }

    private fun configureRecyclerViews() {
        favoritesShelfAdapter = HomeShelfAdapter(
            packageManager = packageManager,
            iconCache = appRepository.iconCache,
            onAppClick = { entry ->
                lastFocusedAnchor = FocusAnchor.FAVORITES_FIRST
                launchApplication(entry)
            },
            onToggleFavorite = { entry -> handleToggleFavorite(entry) },
            onActionClick = { actionId ->
                if (actionId == ACTION_ADD_FAVORITE) {
                    showFavoritesPickerDialog()
                }
            },
            onItemFocused = { item ->
                lastFocusedAnchor = FocusAnchor.FAVORITES_FIRST
                updateFooterForShelfItem(item)
            }
        )
        binding.rvFavorites.apply {
            layoutManager = LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = favoritesShelfAdapter
            setHasFixedSize(true)
            itemAnimator = null
        }

        recentsShelfAdapter = HomeShelfAdapter(
            packageManager = packageManager,
            iconCache = appRepository.iconCache,
            onAppClick = { entry ->
                lastFocusedAnchor = FocusAnchor.RECENTS_FIRST
                launchApplication(entry)
            },
            onToggleFavorite = { entry -> handleToggleFavorite(entry) },
            onActionClick = { actionId ->
                if (actionId == ACTION_ALL_APPS) {
                    switchToTab(HomeTab.ALL_APPS, focusContent = true)
                }
            },
            onItemFocused = { item ->
                lastFocusedAnchor = FocusAnchor.RECENTS_FIRST
                updateFooterForShelfItem(item)
            }
        )
        binding.rvRecents.apply {
            layoutManager = LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = recentsShelfAdapter
            setHasFixedSize(true)
            itemAnimator = null
        }

        appGridAdapter = AppGridAdapter(
            packageManager = packageManager,
            iconCache = appRepository.iconCache,
            onAppClick = { entry ->
                lastFocusedAnchor = FocusAnchor.ALL_APPS_FIRST
                launchApplication(entry)
            },
            onToggleFavorite = { entry -> handleToggleFavorite(entry) },
            onAppFocused = { entry ->
                lastFocusedAnchor = FocusAnchor.ALL_APPS_FIRST
                updateFooterForApp(entry)
            }
        )
        binding.rvAllApps.apply {
            layoutManager = GridLayoutManager(this@MainActivity, GRID_COLUMNS)
            adapter = appGridAdapter
            setHasFixedSize(true)
            itemAnimator = null
        }
    }

    private fun applyCustomizationConfig(config: LauncherCustomizationConfig) {
        binding.heroBannerContainer.visibility = if (config.showBanner) View.VISIBLE else View.GONE
        binding.favoritesSectionContainer.visibility = if (config.showFavorites) View.VISIBLE else View.GONE
        binding.recentsSectionContainer.visibility = if (config.showRecents) View.VISIBLE else View.GONE
        binding.rightSystemPanel.visibility = if (config.showSystemPanel) View.VISIBLE else View.GONE
    }

    private fun applyAdaptiveWallpaperAsync() {
        val config = customizationPreferences.loadConfig()
        applyCustomizationConfig(config)

        if (!config.hasCustomWallpaper) {
            renderDefaultOpaqueTheme()
            return
        }

        backgroundExecutor.execute {
            val bitmap = wallpaperRepository.loadActiveWallpaperBitmap()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (bitmap != null && !bitmap.isRecycled) {
                    renderCustomWallpaperTheme(bitmap, config)
                } else {
                    renderDefaultOpaqueTheme()
                }
            }
        }
    }

    private fun renderCustomWallpaperTheme(
        wallpaperBitmap: android.graphics.Bitmap,
        config: LauncherCustomizationConfig
    ) {
        val transparency = config.panelTransparencyPercent
        val darkness = config.scrimDarknessPercent

        binding.ivLauncherWallpaper.setImageBitmap(wallpaperBitmap)
        binding.ivLauncherWallpaper.visibility = View.VISIBLE
        binding.viewWallpaperScrim.alpha = darkness / 100f
        binding.viewWallpaperScrim.visibility = View.VISIBLE

        // Barra superior translúcida sutil para máxima legibilidad sobre cualquier foto
        binding.topBar.background = AdaptiveSurfaceStyle.buildTopBarGlassDrawable(this, transparency)
        val topPadH = (10 * resources.displayMetrics.density).toInt()
        binding.topBar.setPadding(topPadH, 0, topPadH, 0)

        // Banner de bienvenida en vidrio oscuro translúcido dejando respirar el fondo personalizado
        binding.ivHeroBackground.visibility = View.GONE
        binding.ivHeroCurveOverlay.visibility = View.GONE
        binding.heroBannerContainer.background =
            AdaptiveSurfaceStyle.buildHeroGlassDrawable(this, transparency)

        // Paneles laterales translúcidos
        binding.infoCardModel.background = AdaptiveSurfaceStyle.buildPanelDrawable(this, transparency)
        binding.infoCardAndroid.background = AdaptiveSurfaceStyle.buildPanelDrawable(this, transparency)
        binding.infoCardRam.background = AdaptiveSurfaceStyle.buildPanelDrawable(this, transparency)
        binding.infoCardStorage.background = AdaptiveSurfaceStyle.buildPanelDrawable(this, transparency)
        binding.quickAccessCard.background = AdaptiveSurfaceStyle.buildPanelDrawable(this, transparency)

        // Tarjetas de apps con contenedores semitransparentes (iconos 100 % originales intactos)
        favoritesShelfAdapter.adaptiveTransparencyPercent = transparency
        recentsShelfAdapter.adaptiveTransparencyPercent = transparency
        appGridAdapter.adaptiveTransparencyPercent = transparency
    }

    private fun renderDefaultOpaqueTheme() {
        binding.ivLauncherWallpaper.setImageDrawable(null)
        binding.ivLauncherWallpaper.visibility = View.GONE
        binding.viewWallpaperScrim.visibility = View.GONE

        binding.topBar.background = null
        binding.topBar.setPadding(0, 0, 0, 0)

        binding.ivHeroBackground.visibility = View.VISIBLE
        binding.ivHeroCurveOverlay.visibility = View.VISIBLE
        binding.heroBannerContainer.setBackgroundResource(R.drawable.bg_info_card)

        binding.infoCardModel.setBackgroundResource(R.drawable.bg_info_card)
        binding.infoCardAndroid.setBackgroundResource(R.drawable.bg_info_card)
        binding.infoCardRam.setBackgroundResource(R.drawable.bg_info_card)
        binding.infoCardStorage.setBackgroundResource(R.drawable.bg_info_card)
        binding.quickAccessCard.setBackgroundResource(R.drawable.bg_info_card)

        favoritesShelfAdapter.adaptiveTransparencyPercent = null
        recentsShelfAdapter.adaptiveTransparencyPercent = null
        appGridAdapter.adaptiveTransparencyPercent = null
    }

    private fun switchToTab(tab: HomeTab, focusContent: Boolean) {
        activeTab = tab
        updateActiveTabVisuals()

        if (tab == HomeTab.ALL_APPS) {
            binding.homeDashboardGroup.visibility = View.GONE
            binding.allAppsContainer.visibility = View.VISIBLE
            updateTopBarDownTarget(R.id.rvAllApps)
            if (focusContent) focusAllAppsFirst()
        } else {
            binding.allAppsContainer.visibility = View.GONE
            binding.homeDashboardGroup.visibility = View.VISIBLE
            updateTopBarDownTarget(R.id.rvFavorites)
            if (focusContent) focusFavoritesFirst()
        }
    }

    private fun updateActiveTabVisuals() {
        binding.navHome.isSelected = activeTab == HomeTab.HOME
        binding.navFavorites.isSelected = activeTab == HomeTab.FAVORITES
        binding.navApps.isSelected = activeTab == HomeTab.ALL_APPS
        binding.navFiles.isSelected = false
        binding.navSettings.isSelected = false
    }

    private fun updateTopBarDownTarget(targetId: Int) {
        binding.navHome.nextFocusDownId = targetId
        binding.navFavorites.nextFocusDownId = targetId
        binding.navApps.nextFocusDownId = targetId
        binding.navFiles.nextFocusDownId = targetId
        binding.navSettings.nextFocusDownId = targetId
    }

    private fun loadSystemInfoAsync() {
        backgroundExecutor.execute {
            val summary = LauncherDiagnostics.readHomeSystemSummary(this)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                binding.tvInfoModel.text = summary.modelName
                binding.tvInfoAndroid.text = summary.androidVersion
                binding.tvInfoRam.text = summary.totalRamFormatted
                binding.tvInfoStorage.text = "${summary.storageUsedText} · ${summary.storageFreeText}"
                binding.progressMiniStorage.progress = summary.storageUsedPercent
            }
        }
    }

    private fun loadCatalogAsync(showDoneToast: Boolean) {
        if (cachedApps.isEmpty()) {
            binding.tvAllAppsState.setText(R.string.apps_loading)
            binding.tvAllAppsState.visibility = View.VISIBLE
        }

        val favoriteSet = preferences.getFavoritePackages().toSet()
        backgroundExecutor.execute {
            val snapshot = appRepository.loadCatalog(favoriteSet)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                lastLeanbackCount = snapshot.leanbackCount
                lastStandardCount = snapshot.standardCount
                cachedApps = snapshot.allApps
                renderShelvesAndGrid()

                if (showDoneToast) {
                    Toast.makeText(this, R.string.feedback_scan_done, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun renderShelvesAndGrid() {
        val appsByPackage = cachedApps.associateBy { it.packageName }

        // 1. Favoritos ordenados (reutilizando LauncherPreferences) + tarjeta "+ Agregar"
        val favoritePackages = preferences.getFavoritePackages()
        val favoriteEntries = favoritePackages.mapNotNull { pkg ->
            appsByPackage[pkg]?.copy(isFavorite = true)
        }
        val favoriteSet = favoriteEntries.mapTo(HashSet()) { it.packageName }

        val updatedAllApps = cachedApps.map { app ->
            val fav = favoriteSet.contains(app.packageName)
            if (app.isFavorite == fav) app else app.copy(isFavorite = fav)
        }
        cachedApps = updatedAllApps

        val favoritesShelfItems = buildList {
            favoriteEntries.forEach { add(HomeShelfItem.App(it)) }
            add(
                HomeShelfItem.Action(
                    actionId = ACTION_ADD_FAVORITE,
                    label = getString(R.string.home_tile_add_favorite),
                    iconRes = R.drawable.ic_add_plus
                )
            )
        }
        favoritesShelfAdapter.submitList(favoritesShelfItems) {
            if (!hasAssignedInitialFocus && activeTab != HomeTab.ALL_APPS) {
                hasAssignedInitialFocus = true
                focusFavoritesFirst()
            }
        }

        // 2. Aplicaciones recientes (solo lanzamientos reales desde JVC Clean TV) + "Todas las apps"
        val recentEntries = recentAppsStore.getRecentPackages().mapNotNull { pkg ->
            appsByPackage[pkg]?.copy(isFavorite = favoriteSet.contains(pkg))
        }
        binding.btnClearRecents.visibility = if (recentEntries.isNotEmpty()) View.VISIBLE else View.GONE

        val recentsShelfItems = buildList {
            recentEntries.forEach { add(HomeShelfItem.App(it)) }
            add(
                HomeShelfItem.Action(
                    actionId = ACTION_ALL_APPS,
                    label = getString(R.string.home_tile_all_apps),
                    iconRes = R.drawable.ic_nav_apps
                )
            )
        }
        recentsShelfAdapter.submitList(recentsShelfItems)

        // 3. Catálogo completo (pestaña Aplicaciones)
        binding.tvAllAppsCount.text = getString(R.string.apps_count_format, updatedAllApps.size)
        if (updatedAllApps.isEmpty()) {
            binding.tvAllAppsState.setText(R.string.apps_empty)
            binding.tvAllAppsState.visibility = View.VISIBLE
        } else {
            binding.tvAllAppsState.visibility = View.GONE
        }
        appGridAdapter.submitList(updatedAllApps)
        updateTopBarDownTarget(if (activeTab == HomeTab.ALL_APPS) R.id.rvAllApps else R.id.rvFavorites)
    }

    private fun handleToggleFavorite(entry: AppEntry) {
        val added = preferences.toggleFavorite(entry.packageName)
        renderShelvesAndGrid()
        val msgRes = if (added) R.string.favorite_added else R.string.favorite_removed
        Toast.makeText(this, getString(msgRes, entry.label), Toast.LENGTH_SHORT).show()
        updateFooterForApp(entry.copy(isFavorite = added))
    }

    private fun launchApplication(entry: AppEntry) {
        when (appRepository.launchApp(entry)) {
            is AppRepository.LaunchResult.Success -> {
                recentAppsStore.recordLaunch(entry.packageName)
                renderShelvesAndGrid()
            }
            is AppRepository.LaunchResult.NotInstalledOrDisabled -> {
                Toast.makeText(
                    this,
                    getString(R.string.launch_error_not_installed, entry.label),
                    Toast.LENGTH_LONG
                ).show()
                loadCatalogAsync(showDoneToast = false)
            }
            is AppRepository.LaunchResult.NoLaunchActivity -> {
                Toast.makeText(
                    this,
                    getString(R.string.launch_error_no_activity, entry.label),
                    Toast.LENGTH_SHORT
                ).show()
            }
            is AppRepository.LaunchResult.Failed -> {
                Toast.makeText(
                    this,
                    getString(R.string.launch_error_generic, entry.label),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun restoreFocusIfNeeded() {
        if (currentFocus != null && currentFocus?.isShown == true) return
        when (lastFocusedAnchor) {
            FocusAnchor.NAV_FILES -> binding.navFiles.post { binding.navFiles.requestFocus() }
            FocusAnchor.NAV_SETTINGS -> binding.navSettings.post { binding.navSettings.requestFocus() }
            FocusAnchor.QUICK_FILES -> binding.btnQuickAccessFiles.post { binding.btnQuickAccessFiles.requestFocus() }
            FocusAnchor.QUICK_DOWNLOADS -> binding.btnQuickAccessDownloads.post { binding.btnQuickAccessDownloads.requestFocus() }
            FocusAnchor.QUICK_CLEAN -> binding.btnQuickAccessClean.post { binding.btnQuickAccessClean.requestFocus() }
            FocusAnchor.ALL_APPS_FIRST -> if (activeTab == HomeTab.ALL_APPS) focusAllAppsFirst() else focusFavoritesFirst()
            FocusAnchor.RECENTS_FIRST -> focusRecentsFirst()
            FocusAnchor.FAVORITES_FIRST -> focusFavoritesFirst()
        }
    }

    private fun focusFavoritesFirst() {
        binding.rvFavorites.post {
            if (isFinishing || isDestroyed) return@post
            binding.rvFavorites.scrollToPosition(0)
            val target = binding.rvFavorites.findViewHolderForAdapterPosition(0)?.itemView
            if (target != null) {
                target.requestFocus()
            } else {
                binding.navHome.requestFocus()
            }
        }
    }

    private fun focusRecentsFirst() {
        binding.rvRecents.post {
            if (isFinishing || isDestroyed) return@post
            binding.rvRecents.scrollToPosition(0)
            val target = binding.rvRecents.findViewHolderForAdapterPosition(0)?.itemView
            if (target != null) {
                target.requestFocus()
            } else {
                focusFavoritesFirst()
            }
        }
    }

    private fun focusAllAppsFirst() {
        binding.rvAllApps.post {
            if (isFinishing || isDestroyed) return@post
            binding.rvAllApps.scrollToPosition(0)
            val holder = binding.rvAllApps.findViewHolderForAdapterPosition(0)
            val target = holder?.itemView?.findViewById<View>(R.id.appTileRoot) ?: holder?.itemView
            if (target != null) {
                target.requestFocus()
            } else {
                binding.navApps.requestFocus()
            }
        }
    }

    private fun updateFooterForShelfItem(item: HomeShelfItem) {
        when (item) {
            is HomeShelfItem.App -> updateFooterForApp(item.entry)
            is HomeShelfItem.Action -> {
                binding.tvFooterHint.setText(R.string.footer_hint_default)
                binding.tvFocusIndicator.text = item.label
            }
        }
    }

    private fun updateFooterForApp(entry: AppEntry) {
        binding.tvFooterHint.setText(
            if (entry.isFavorite) R.string.footer_hint_app_remove else R.string.footer_hint_app_add
        )
        binding.tvFocusIndicator.text = entry.label
    }

    private fun showFavoritesPickerDialog() {
        activeDialog?.dismiss()

        val dialog = Dialog(this, R.style.Theme_JvcCleanTv_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val pickerBinding = DialogFavoritesPickerBinding.inflate(layoutInflater)
        dialog.setContentView(pickerBinding.root)

        val pickerAdapter = FavoritesPickerAdapter(
            packageManager = packageManager,
            iconCache = appRepository.iconCache,
            isFavorite = { pkg -> preferences.isFavorite(pkg) },
            onToggleFavorite = { entry ->
                preferences.toggleFavorite(entry.packageName)
                renderShelvesAndGrid()
            }
        )

        pickerBinding.rvFavoritesPicker.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = pickerAdapter
            itemAnimator = null
        }
        pickerAdapter.submitList(cachedApps)

        pickerBinding.btnPickerDone.setOnClickListener { dialog.dismiss() }
        dialog.setOnShowListener {
            pickerBinding.rvFavoritesPicker.post {
                val first = pickerBinding.rvFavoritesPicker.findViewHolderForAdapterPosition(0)?.itemView
                if (first != null) first.requestFocus() else pickerBinding.btnPickerDone.requestFocus()
            }
        }
        dialog.setOnDismissListener {
            activeDialog = null
            focusFavoritesFirst()
        }
        activeDialog = dialog
        dialog.show()
    }

    private fun showSettingsHubDialog() {
        activeDialog?.dismiss()

        val dialog = Dialog(this, R.style.Theme_JvcCleanTv_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val hubBinding = DialogSettingsHubBinding.inflate(layoutInflater)
        dialog.setContentView(hubBinding.root)

        hubBinding.btnHubWallpaper.setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(this, WallpaperSettingsActivity::class.java))
        }
        hubBinding.btnHubTvSettings.setOnClickListener {
            dialog.dismiss()
            openTvSystemSettings()
        }
        hubBinding.btnHubDefaultHome.setOnClickListener {
            dialog.dismiss()
            openDefaultHomeSelector()
        }
        hubBinding.btnHubApkManager.setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(this, ApkManagerActivity::class.java))
        }
        hubBinding.btnHubDiagnostics.setOnClickListener {
            dialog.dismiss()
            showDiagnosticsDialog()
        }
        hubBinding.btnHubClose.setOnClickListener { dialog.dismiss() }

        dialog.setOnShowListener { hubBinding.btnHubWallpaper.requestFocus() }
        dialog.setOnDismissListener { activeDialog = null }
        activeDialog = dialog
        dialog.show()
    }

    private fun showDiagnosticsDialog() {
        activeDialog?.dismiss()

        val dialog = Dialog(this, R.style.Theme_JvcCleanTv_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val dialogBinding = DialogDiagnosticsBinding.inflate(layoutInflater)
        dialog.setContentView(dialogBinding.root)

        val isDefaultHome = LauncherDiagnostics.isDefaultHomeLauncher(this)
        if (isDefaultHome) {
            dialogBinding.dialogStatusDot.setBackgroundResource(R.drawable.dot_status_active)
            dialogBinding.dialogStatusTitle.setText(R.string.status_default_active)
            dialogBinding.dialogStatusDetail.setText(R.string.status_active_detail)
        } else {
            dialogBinding.dialogStatusDot.setBackgroundResource(R.drawable.dot_status_standby)
            dialogBinding.dialogStatusTitle.setText(R.string.status_default_standby)
            dialogBinding.dialogStatusDetail.setText(R.string.status_standby_detail)
        }

        val snapshot = LauncherDiagnostics.readDeviceSnapshot(this)
        dialogBinding.dialogSpecSystem.text = snapshot.systemSummary
        dialogBinding.dialogSpecAbi.text = snapshot.abiSummary
        dialogBinding.dialogSpecDisplay.text = snapshot.displaySummary
        dialogBinding.dialogSpecRam.text = snapshot.ramSummary

        val homeCount = LauncherDiagnostics.discoverInstalledPackages(this).homeLauncherCount
        dialogBinding.dialogPackagesSummary.text = getString(
            R.string.packages_summary_format,
            lastLeanbackCount,
            lastStandardCount,
            homeCount
        )

        dialogBinding.btnDialogChooseHome.setOnClickListener {
            dialog.dismiss()
            openDefaultHomeSelector()
        }
        dialogBinding.btnDialogRescan.setOnClickListener {
            loadCatalogAsync(showDoneToast = true)
            dialog.dismiss()
        }
        dialogBinding.btnDialogClose.setOnClickListener { dialog.dismiss() }

        dialog.setOnShowListener { dialogBinding.btnDialogClose.requestFocus() }
        dialog.setOnDismissListener { activeDialog = null }
        activeDialog = dialog
        dialog.show()
    }

    private fun openDefaultHomeSelector() {
        val homeSettingsIntent = Intent(Settings.ACTION_HOME_SETTINGS)
        try {
            startActivity(homeSettingsIntent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.feedback_home_settings_fallback, Toast.LENGTH_LONG).show()
            openTvSystemSettings()
        }
    }

    private fun openTvSystemSettings() {
        val settingsIntent = Intent(Settings.ACTION_SETTINGS)
        try {
            startActivity(settingsIntent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.feedback_intent_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun registerPackageChangeReceiver() {
        if (isPackageReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            this,
            packageChangeReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isPackageReceiverRegistered = true
    }

    private fun unregisterPackageChangeReceiver() {
        if (!isPackageReceiverRegistered) return
        try {
            unregisterReceiver(packageChangeReceiver)
        } catch (_: IllegalArgumentException) {
            // Ya estaba desregistrado
        }
        isPackageReceiverRegistered = false
    }

    private companion object {
        const val GRID_COLUMNS = 5
        const val ACTION_ADD_FAVORITE = "add_favorite"
        const val ACTION_ALL_APPS = "all_apps"
    }
}
