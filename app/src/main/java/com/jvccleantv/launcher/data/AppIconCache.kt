package com.jvccleantv.launcher.data

import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.util.LruCache

/**
 * Caché acotada en memoria para los iconos reales de aplicaciones instaladas.
 * Evita consultar PackageManager y decodificar recursos repetidamente al navegar con DPAD,
 * protegiendo la RAM limitada (1,5 GB) mediante un límite estricto de entradas.
 */
class AppIconCache(maxEntries: Int = DEFAULT_MAX_ENTRIES) {

    private val cache = LruCache<String, Drawable>(maxEntries)

    fun get(packageName: String): Drawable? = cache.get(packageName)

    fun getOrLoad(
        packageManager: PackageManager,
        packageName: String,
        activityInfo: ActivityInfo? = null
    ): Drawable? {
        cache.get(packageName)?.let { return it }

        val loaded = loadSafely(packageManager, packageName, activityInfo)
        if (loaded != null) {
            cache.put(packageName, loaded)
        }
        return loaded
    }

    fun evict(packageName: String) {
        cache.remove(packageName)
    }

    fun clear() {
        cache.evictAll()
    }

    private fun loadSafely(
        pm: PackageManager,
        packageName: String,
        activityInfo: ActivityInfo?
    ): Drawable? {
        return try {
            activityInfo?.loadIcon(pm) ?: pm.getApplicationIcon(packageName)
        } catch (_: Exception) {
            try {
                pm.getApplicationIcon(packageName)
            } catch (_: Exception) {
                null
            }
        }
    }

    private companion object {
        const val DEFAULT_MAX_ENTRIES = 64
    }
}
