package com.jvccleantv.launcher.storage

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.jvccleantv.launcher.R
import java.io.File

/**
 * Gestiona de forma oficial el acceso a almacenamiento compartido, unidades USB y SAF
 * respetando las restricciones de Android 11 (API 30).
 */
object StorageAccessHelper {

    fun hasAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

    fun hasLegacyReadPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasAnySharedStorageAccess(context: Context): Boolean {
        return hasAllFilesAccess() || hasLegacyReadPermission(context)
    }

    fun isDocumentTreePickerAvailable(context: Context): Boolean {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        return resolveActivityCompat(context.packageManager, intent) != null
    }

    fun buildAllFilesAccessIntent(context: Context): Intent {
        val appSpecific = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        return if (resolveActivityCompat(context.packageManager, appSpecific) != null) {
            appSpecific
        } else {
            Intent(Settings.ACTION_SETTINGS)
        }
    }

    fun buildDocumentTreeIntent(): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
    }

    fun persistTreePermission(context: Context, treeUri: Uri, flags: Int): Boolean {
        val takeFlags = flags and (
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        return try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                if (takeFlags != 0) takeFlags else Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun getFileContentUri(context: Context, file: File): Uri? {
        if (!PathSafetyGuard.isSafeUserDirectory(file)) return null
        return try {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * Descubre ubicaciones accesibles: Almacenamiento compartido, Descargas,
     * volúmenes USB montados (vía StorageManager) y carpetas SAF autorizadas.
     */
    fun getAvailableLocations(context: Context): List<StorageLocation> {
        val locations = mutableListOf<StorageLocation>()

        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (downloadsDir != null && PathSafetyGuard.isSafeUserDirectory(downloadsDir)) {
            locations.add(
                StorageLocation(
                    id = "downloads",
                    label = context.getString(R.string.location_downloads),
                    subtitle = downloadsDir.name,
                    type = StorageLocationType.DOWNLOADS,
                    directory = downloadsDir
                )
            )
        }

        val sharedRoot = Environment.getExternalStorageDirectory()
        if (sharedRoot != null && PathSafetyGuard.isSafeUserDirectory(sharedRoot)) {
            locations.add(
                StorageLocation(
                    id = "shared_root",
                    label = context.getString(R.string.location_internal_shared),
                    subtitle = context.getString(R.string.location_internal_subtitle),
                    type = StorageLocationType.SHARED_ROOT,
                    directory = sharedRoot
                )
            )
        }

        // Volúmenes USB removibles expuestos por StorageManager en Android 11 (API 30+)
        val storageManager = context.getSystemService(StorageManager::class.java)
        storageManager?.storageVolumes.orEmpty().forEach { volume ->
            if (volume.isRemovable && volume.state == Environment.MEDIA_MOUNTED) {
                val dir = volume.directory
                if (dir != null && PathSafetyGuard.isSafeUserDirectory(dir)) {
                    val label = volume.getDescription(context)?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.location_usb_default)
                    locations.add(
                        StorageLocation(
                            id = "usb:${dir.absolutePath}",
                            label = label,
                            subtitle = context.getString(R.string.location_usb_subtitle),
                            type = StorageLocationType.USB_DRIVE,
                            directory = dir
                        )
                    )
                }
            }
        }

        // Carpetas vinculadas persistentemente mediante SAF (ACTION_OPEN_DOCUMENT_TREE)
        val persisted = try {
            context.contentResolver.persistedUriPermissions
        } catch (_: Exception) {
            emptyList()
        }
        persisted.filter { it.isReadPermission }.forEach { perm ->
            val uri = perm.uri
            val label = resolveSafTreeLabel(uri, context)
            locations.add(
                StorageLocation(
                    id = "saf:$uri",
                    label = label,
                    subtitle = context.getString(R.string.location_saf_subtitle),
                    type = StorageLocationType.SAF_TREE,
                    treeUri = uri
                )
            )
        }

        return locations
    }

    private fun resolveSafTreeLabel(treeUri: Uri, context: Context): String {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val clean = docId.substringAfter(':', docId).substringAfterLast('/').trim()
            if (clean.isNotEmpty()) clean else context.getString(R.string.location_saf_default)
        } catch (_: Exception) {
            context.getString(R.string.location_saf_default)
        }
    }

    private fun resolveActivityCompat(pm: PackageManager, intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, 0)
        }
}
