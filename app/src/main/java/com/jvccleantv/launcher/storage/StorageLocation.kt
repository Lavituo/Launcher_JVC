package com.jvccleantv.launcher.storage

import android.net.Uri
import java.io.File

/**
 * Guardia de seguridad de rutas para respetar estrictamente las restricciones de Android 11.
 * Impide navegar, leer o escribir en particiones del sistema o directorios privados de otras apps.
 */
object PathSafetyGuard {

    private val blockedPrefixes = listOf(
        "/system",
        "/vendor",
        "/product",
        "/odm",
        "/system_ext",
        "/apex",
        "/data",
        "/proc",
        "/sys",
        "/dev",
        "/acct",
        "/config",
        "/root",
        "/sbin"
    )

    fun isSafeUserDirectory(file: File): Boolean {
        val canonical = try {
            file.canonicalPath
        } catch (_: Exception) {
            return false
        }
        return isSafeCanonicalPath(canonical)
    }

    fun isSafeCanonicalPath(canonicalPath: String): Boolean {
        val normalized = canonicalPath.replace('\\', '/').trimEnd('/')
        if (normalized.isEmpty()) return false

        for (blocked in blockedPrefixes) {
            if (normalized == blocked || normalized.startsWith("$blocked/")) {
                return false
            }
        }

        // Bloquear directorios privados de otras aplicaciones en almacenamiento compartido
        if (normalized.contains("/Android/data") ||
            normalized.contains("/Android/obb") ||
            normalized.contains("/Android/sandbox")
        ) {
            return false
        }

        return normalized.startsWith("/storage/") || normalized.startsWith("/mnt/media_rw/")
    }

    fun isValidFolderName(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return false
        if (trimmed.length > 100) return false
        return !trimmed.contains('/') &&
            !trimmed.contains('\\') &&
            !trimmed.contains('\u0000')
    }
}

enum class StorageLocationType {
    SHARED_ROOT,
    DOWNLOADS,
    USB_DRIVE,
    SAF_TREE
}

/**
 * Ubicación accesible mostrada en el panel lateral del explorador y escaneada en APK/Almacenamiento.
 */
data class StorageLocation(
    val id: String,
    val label: String,
    val subtitle: String,
    val type: StorageLocationType,
    val directory: File? = null,
    val treeUri: Uri? = null
)
