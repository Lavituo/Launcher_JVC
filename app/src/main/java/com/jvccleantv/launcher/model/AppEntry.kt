package com.jvccleantv.launcher.model

/**
 * Representa una aplicación instalada y lanzable en el televisor.
 * Se mantiene liviana (sin Drawable embebido); los iconos se gestionan desde AppIconCache.
 */
data class AppEntry(
    val packageName: String,
    val activityName: String,
    val label: String,
    val isLeanback: Boolean,
    val isFavorite: Boolean
)
