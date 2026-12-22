package com.jvccleantv.launcher.apk

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.LruCache
import com.jvccleantv.launcher.storage.PathSafetyGuard
import com.jvccleantv.launcher.storage.StorageAccessHelper
import com.jvccleantv.launcher.storage.StorageLocationType
import java.io.File
import java.util.Locale

/**
 * Repositorio para descubrir, inspeccionar y eliminar archivos .apk descargados.
 * Limita la profundidad de búsqueda y mantiene una caché acotada de iconos en memoria
 * para proteger la RAM limitada (1,5 GB) del televisor.
 */
class ApkRepository(private val context: Context) {

    val iconCache = LruCache<String, Drawable>(MAX_CACHED_ICONS)

    fun scanAccessibleApks(): List<ApkItem> {
        val locations = StorageAccessHelper.getAvailableLocations(context)
        val seenIds = HashSet<String>()
        val collected = mutableListOf<ApkItem>()

        for (location in locations) {
            if (collected.size >= MAX_APKS_TOTAL) break
            if (location.treeUri != null) {
                val rootDocId = try {
                    DocumentsContract.getTreeDocumentId(location.treeUri)
                } catch (_: Exception) {
                    continue
                }
                scanSafForApks(
                    treeUri = location.treeUri,
                    parentDocId = rootDocId,
                    locationLabel = location.label,
                    depth = 0,
                    seenIds = seenIds,
                    output = collected
                )
            } else {
                val dir = location.directory ?: continue
                if (!PathSafetyGuard.isSafeUserDirectory(dir)) continue
                val maxDepth = if (location.type == StorageLocationType.DOWNLOADS) 3 else MAX_SCAN_DEPTH
                scanDirectoryForApks(
                    dir = dir,
                    rootLabel = location.label,
                    depth = 0,
                    maxDepth = maxDepth,
                    seenIds = seenIds,
                    output = collected
                )
            }
        }

        return collected.sortedByDescending { it.lastModifiedMs }
    }

    fun loadApkIcon(item: ApkItem): Drawable? {
        iconCache.get(item.id)?.let { return it }
        val file = item.file ?: return null
        if (!file.exists() || !PathSafetyGuard.isSafeUserDirectory(file)) return null

        val pm = context.packageManager
        val info = getArchiveInfoCompat(pm, file.absolutePath) ?: return null
        val appInfo = info.applicationInfo ?: return null
        appInfo.sourceDir = file.absolutePath
        appInfo.publicSourceDir = file.absolutePath

        val icon = try {
            appInfo.loadIcon(pm)
        } catch (_: Exception) {
            null
        }
        if (icon != null) {
            iconCache.put(item.id, icon)
        }
        return icon
    }

    fun deleteApkFile(item: ApkItem): Boolean {
        iconCache.remove(item.id)
        return if (item.documentUri != null) {
            try {
                DocumentsContract.deleteDocument(context.contentResolver, item.documentUri)
            } catch (_: Exception) {
                false
            }
        } else {
            val target = item.file ?: return false
            if (!PathSafetyGuard.isSafeUserDirectory(target) || target.isDirectory) return false
            try {
                target.delete()
            } catch (_: SecurityException) {
                false
            }
        }
    }

    fun clearCaches() {
        iconCache.evictAll()
    }

    private fun scanDirectoryForApks(
        dir: File,
        rootLabel: String,
        depth: Int,
        maxDepth: Int,
        seenIds: MutableSet<String>,
        output: MutableList<ApkItem>
    ) {
        if (depth > maxDepth || output.size >= MAX_APKS_TOTAL) return
        if (!PathSafetyGuard.isSafeUserDirectory(dir)) return

        val children = try {
            dir.listFiles()
        } catch (_: SecurityException) {
            null
        } ?: return

        for (child in children) {
            if (output.size >= MAX_APKS_TOTAL) break
            if (!PathSafetyGuard.isSafeUserDirectory(child)) continue

            if (child.isDirectory) {
                // Omitir carpetas ocultas o sistema Android para evitar escaneos innecesarios
                if (child.name.startsWith(".") || child.name.equals("Android", ignoreCase = true)) {
                    continue
                }
                scanDirectoryForApks(
                    dir = child,
                    rootLabel = rootLabel,
                    depth = depth + 1,
                    maxDepth = maxDepth,
                    seenIds = seenIds,
                    output = output
                )
            } else if (child.name.lowercase(Locale.ROOT).endsWith(".apk")) {
                val canonical = try {
                    child.canonicalPath
                } catch (_: Exception) {
                    child.absolutePath
                }
                if (seenIds.add(canonical)) {
                    output.add(inspectFileApk(child, rootLabel))
                }
            }
        }
    }

    private fun scanSafForApks(
        treeUri: Uri,
        parentDocId: String,
        locationLabel: String,
        depth: Int,
        seenIds: MutableSet<String>,
        output: MutableList<ApkItem>
    ) {
        if (depth > 2 || output.size >= MAX_APKS_TOTAL) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext() && output.size < MAX_APKS_TOTAL) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: continue else continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        scanSafForApks(treeUri, docId, locationLabel, depth + 1, seenIds, output)
                    } else if (name.lowercase(Locale.ROOT).endsWith(".apk")) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        if (seenIds.add(docUri.toString())) {
                            val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                cursor.getLong(sizeIdx).coerceAtLeast(0L)
                            } else {
                                0L
                            }
                            val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                                cursor.getLong(modIdx)
                            } else {
                                0L
                            }
                            output.add(
                                ApkItem(
                                    id = docUri.toString(),
                                    fileName = name,
                                    displayLocation = locationLabel,
                                    sizeBytes = size,
                                    lastModifiedMs = mod,
                                    documentUri = docUri,
                                    isValidApk = size > 0L,
                                    isCompatibleWithDevice = size > 0L
                                )
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Ignorar árbol inaccesible sin detener el escaneo
        }
    }

    private fun inspectFileApk(file: File, rootLabel: String): ApkItem {
        val pm = context.packageManager
        val info = getArchiveInfoCompat(pm, file.absolutePath)
        val parentName = file.parentFile?.name?.takeIf { it.isNotBlank() }
        val displayLoc = if (parentName != null && !parentName.equals(rootLabel, ignoreCase = true)) {
            "$rootLabel / $parentName"
        } else {
            rootLabel
        }

        if (info == null) {
            return ApkItem(
                id = file.absolutePath,
                fileName = file.name,
                displayLocation = displayLoc,
                sizeBytes = file.length().coerceAtLeast(0L),
                lastModifiedMs = file.lastModified(),
                file = file,
                isValidApk = false,
                isCompatibleWithDevice = false
            )
        }

        val appInfo = info.applicationInfo
        val appLabel = if (appInfo != null) {
            appInfo.sourceDir = file.absolutePath
            appInfo.publicSourceDir = file.absolutePath
            try {
                appInfo.loadLabel(pm)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        val minSdk = appInfo?.minSdkVersion
        val compatible = minSdk == null || minSdk <= Build.VERSION.SDK_INT

        return ApkItem(
            id = file.absolutePath,
            fileName = file.name,
            displayLocation = displayLoc,
            sizeBytes = file.length().coerceAtLeast(0L),
            lastModifiedMs = file.lastModified(),
            file = file,
            appName = appLabel,
            packageName = info.packageName,
            versionName = info.versionName,
            versionCode = info.longVersionCode,
            minSdkVersion = minSdk,
            isValidApk = true,
            isCompatibleWithDevice = compatible
        )
    }

    private fun getArchiveInfoCompat(pm: PackageManager, archivePath: String): PackageInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(archivePath, 0)
            }
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val MAX_CACHED_ICONS = 32
        const val MAX_SCAN_DEPTH = 3
        const val MAX_APKS_TOTAL = 80
    }
}
