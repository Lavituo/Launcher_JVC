package com.jvccleantv.launcher.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Historial liviano de aplicaciones iniciadas exclusivamente desde JVC Clean TV.
 * No usa servicios permanentes ni monitorea actividad externa del sistema.
 * Mantiene orden del más reciente al más antiguo, evita duplicados y limita su tamaño.
 */
class RecentAppsStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun getRecentPackages(): List<String> {
        val raw = prefs.getString(KEY_RECENT_PACKAGES, null)
        if (raw.isNullOrBlank()) return emptyList()
        val result = LinkedHashSet<String>()
        raw.split(SEPARATOR).forEach { entry ->
            val pkg = entry.trim()
            if (pkg.isNotEmpty() && result.size < MAX_HISTORY_SIZE) {
                result.add(pkg)
            }
        }
        return result.toList()
    }

    fun recordLaunch(packageName: String) {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return

        val updated = ArrayList<String>(MAX_HISTORY_SIZE)
        updated.add(cleanPkg)
        for (existing in getRecentPackages()) {
            if (existing != cleanPkg && updated.size < MAX_HISTORY_SIZE) {
                updated.add(existing)
            }
        }
        prefs.edit()
            .putString(KEY_RECENT_PACKAGES, updated.joinToString(SEPARATOR))
            .apply()
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_RECENT_PACKAGES).apply()
    }

    private companion object {
        const val PREFS_NAME = "jvc_clean_tv_prefs"
        const val KEY_RECENT_PACKAGES = "recent_launched_packages"
        const val SEPARATOR = "\n"
        const val MAX_HISTORY_SIZE = 12
    }
}
