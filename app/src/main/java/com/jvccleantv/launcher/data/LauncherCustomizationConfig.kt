package com.jvccleantv.launcher.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Configuración local de personalización de JVC Clean TV:
 * fondo de pantalla completo, intensidad de transparencia de paneles, oscurecimiento
 * de contraste y visibilidad/orden de secciones para futuras ampliaciones.
 */
data class LauncherCustomizationConfig(
    val wallpaperSource: String? = null,
    val hasCustomWallpaper: Boolean = false,
    val panelTransparencyPercent: Int = DEFAULT_PANEL_TRANSPARENCY,
    val scrimDarknessPercent: Int = DEFAULT_SCRIM_DARKNESS,
    val themeId: String = DEFAULT_THEME_ID,
    val showBanner: Boolean = true,
    val showFavorites: Boolean = true,
    val showRecents: Boolean = true,
    val showSystemPanel: Boolean = true,
    val sectionOrder: List<String> = DEFAULT_SECTION_ORDER
) {
    companion object {
        const val DEFAULT_THEME_ID = "obsidian_gold"
        const val DEFAULT_PANEL_TRANSPARENCY = 30
        const val DEFAULT_SCRIM_DARKNESS = 45
        const val MIN_PANEL_TRANSPARENCY = 0
        const val MAX_PANEL_TRANSPARENCY = 70
        const val MIN_SCRIM_DARKNESS = 15
        const val MAX_SCRIM_DARKNESS = 80
        val DEFAULT_SECTION_ORDER = listOf("banner", "favorites", "recents")
    }
}

class CustomizationPreferences(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun loadConfig(): LauncherCustomizationConfig {
        val rawOrder = prefs.getString(KEY_SECTION_ORDER, null)
        val parsedOrder = rawOrder
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
            ?: LauncherCustomizationConfig.DEFAULT_SECTION_ORDER

        val transparency = prefs.getInt(
            KEY_PANEL_TRANSPARENCY,
            LauncherCustomizationConfig.DEFAULT_PANEL_TRANSPARENCY
        ).coerceIn(
            LauncherCustomizationConfig.MIN_PANEL_TRANSPARENCY,
            LauncherCustomizationConfig.MAX_PANEL_TRANSPARENCY
        )

        val darkness = prefs.getInt(
            KEY_SCRIM_DARKNESS,
            LauncherCustomizationConfig.DEFAULT_SCRIM_DARKNESS
        ).coerceIn(
            LauncherCustomizationConfig.MIN_SCRIM_DARKNESS,
            LauncherCustomizationConfig.MAX_SCRIM_DARKNESS
        )

        return LauncherCustomizationConfig(
            wallpaperSource = prefs.getString(KEY_WALLPAPER_SOURCE, null),
            hasCustomWallpaper = prefs.getBoolean(KEY_HAS_CUSTOM_WALLPAPER, false),
            panelTransparencyPercent = transparency,
            scrimDarknessPercent = darkness,
            themeId = prefs.getString(KEY_THEME_ID, LauncherCustomizationConfig.DEFAULT_THEME_ID)
                ?: LauncherCustomizationConfig.DEFAULT_THEME_ID,
            showBanner = prefs.getBoolean(KEY_SHOW_BANNER, true),
            showFavorites = prefs.getBoolean(KEY_SHOW_FAVORITES, true),
            showRecents = prefs.getBoolean(KEY_SHOW_RECENTS, true),
            showSystemPanel = prefs.getBoolean(KEY_SHOW_SYSTEM_PANEL, true),
            sectionOrder = parsedOrder
        )
    }

    fun saveConfig(config: LauncherCustomizationConfig) {
        prefs.edit()
            .putString(KEY_WALLPAPER_SOURCE, config.wallpaperSource)
            .putBoolean(KEY_HAS_CUSTOM_WALLPAPER, config.hasCustomWallpaper)
            .putInt(
                KEY_PANEL_TRANSPARENCY,
                config.panelTransparencyPercent.coerceIn(
                    LauncherCustomizationConfig.MIN_PANEL_TRANSPARENCY,
                    LauncherCustomizationConfig.MAX_PANEL_TRANSPARENCY
                )
            )
            .putInt(
                KEY_SCRIM_DARKNESS,
                config.scrimDarknessPercent.coerceIn(
                    LauncherCustomizationConfig.MIN_SCRIM_DARKNESS,
                    LauncherCustomizationConfig.MAX_SCRIM_DARKNESS
                )
            )
            .putString(KEY_THEME_ID, config.themeId)
            .putBoolean(KEY_SHOW_BANNER, config.showBanner)
            .putBoolean(KEY_SHOW_FAVORITES, config.showFavorites)
            .putBoolean(KEY_SHOW_RECENTS, config.showRecents)
            .putBoolean(KEY_SHOW_SYSTEM_PANEL, config.showSystemPanel)
            .putString(KEY_SECTION_ORDER, config.sectionOrder.joinToString(","))
            .apply()
    }

    fun resetWallpaperToDefault() {
        val current = loadConfig()
        saveConfig(
            current.copy(
                wallpaperSource = null,
                hasCustomWallpaper = false,
                panelTransparencyPercent = LauncherCustomizationConfig.DEFAULT_PANEL_TRANSPARENCY,
                scrimDarknessPercent = LauncherCustomizationConfig.DEFAULT_SCRIM_DARKNESS
            )
        )
    }

    private companion object {
        const val PREFS_NAME = "jvc_clean_tv_prefs"
        const val KEY_WALLPAPER_SOURCE = "custom_banner_uri"
        const val KEY_HAS_CUSTOM_WALLPAPER = "custom_has_wallpaper"
        const val KEY_PANEL_TRANSPARENCY = "custom_panel_transparency"
        const val KEY_SCRIM_DARKNESS = "custom_scrim_darkness"
        const val KEY_THEME_ID = "custom_theme_id"
        const val KEY_SHOW_BANNER = "custom_show_banner"
        const val KEY_SHOW_FAVORITES = "custom_show_favorites"
        const val KEY_SHOW_RECENTS = "custom_show_recents"
        const val KEY_SHOW_SYSTEM_PANEL = "custom_show_system_panel"
        const val KEY_SECTION_ORDER = "custom_section_order"
    }
}
