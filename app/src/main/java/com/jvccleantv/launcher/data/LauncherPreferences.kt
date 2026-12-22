package com.jvccleantv.launcher.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Almacenamiento local liviano para preferencias y favoritos de JVC Clean TV.
 * Utiliza SharedPreferences sin bases de datos pesadas ni servicios en segundo plano.
 * Preserva el orden de los favoritos, evita duplicados y sobrevive reinicios del televisor.
 */
class LauncherPreferences(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun isInitialized(): Boolean = prefs.getBoolean(KEY_INITIALIZED, false)

    fun markInitialized() {
        if (!isInitialized()) {
            prefs.edit().putBoolean(KEY_INITIALIZED, true).apply()
        }
    }

    /**
     * Devuelve la lista ordenada y sin duplicados de package names marcados como favoritos.
     */
    fun getFavoritePackages(): List<String> {
        val serialized = prefs.getString(KEY_FAVORITE_PACKAGES_ORDERED, null)
        if (serialized != null) {
            if (serialized.isBlank()) return emptyList()
            val result = LinkedHashSet<String>()
            serialized.split(SEPARATOR).forEach { raw ->
                val pkg = raw.trim()
                if (pkg.isNotEmpty()) result.add(pkg)
            }
            return result.toList()
        }

        // Migración transparente desde el StringSet inicial de Fase 1 si existiera
        val legacy = prefs.getStringSet(KEY_FAVORITE_PACKAGES_LEGACY, emptySet())
            ?.filter { it.isNotBlank() }
            ?.sorted()
            ?: emptyList()
        if (legacy.isNotEmpty()) {
            saveFavoritePackages(legacy)
        }
        return legacy
    }

    fun isFavorite(packageName: String): Boolean {
        return getFavoritePackages().contains(packageName)
    }

    /**
     * Alterna el estado favorito de un paquete garantizando ausencia de duplicados.
     * Devuelve true si quedó marcado como favorito, false si fue removido.
     */
    fun toggleFavorite(packageName: String): Boolean {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return false

        val current = LinkedHashSet(getFavoritePackages())
        val added = if (current.contains(cleanPkg)) {
            current.remove(cleanPkg)
            false
        } else {
            current.add(cleanPkg)
            true
        }
        saveFavoritePackages(current.toList())
        return added
    }

    fun saveFavoritePackages(packages: Collection<String>) {
        val uniqueOrdered = LinkedHashSet<String>()
        packages.forEach { raw ->
            val pkg = raw.trim()
            if (pkg.isNotEmpty()) uniqueOrdered.add(pkg)
        }
        prefs.edit()
            .putString(KEY_FAVORITE_PACKAGES_ORDERED, uniqueOrdered.joinToString(SEPARATOR))
            .remove(KEY_FAVORITE_PACKAGES_LEGACY)
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "jvc_clean_tv_prefs"
        const val KEY_INITIALIZED = "initialized"
        const val KEY_FAVORITE_PACKAGES_LEGACY = "favorite_packages"
        const val KEY_FAVORITE_PACKAGES_ORDERED = "favorite_packages_ordered"
        const val SEPARATOR = "\n"
    }
}
