package com.jvccleantv.launcher.wallpaper

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.LruCache
import com.jvccleantv.launcher.data.CustomizationPreferences
import com.jvccleantv.launcher.storage.FileFormatters
import com.jvccleantv.launcher.storage.PathSafetyGuard
import com.jvccleantv.launcher.storage.StorageAccessHelper
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Gestiona descubrimiento, vista previa optimizada, persistencia y caché acotada del fondo de pantalla.
 * Decodifica siempre con inJustDecodeBounds + inSampleSize y formato RGB_565 (máx. 1280x720 ≈ 1.8 MB RAM)
 * para evitar picos de memoria en televisores ARMv7 de 1,5 GB de RAM.
 */
class WallpaperRepository(private val context: Context) {

    val thumbnailCache = LruCache<String, Bitmap>(MAX_THUMBNAILS)

    private val customizationPreferences = CustomizationPreferences(context)

    fun isSystemImagePickerAvailable(): Boolean {
        val intent = buildSystemImagePickerIntent()
        val pm = context.packageManager
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, android.content.pm.PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, 0)
        }
        return resolved != null
    }

    fun buildSystemImagePickerIntent(): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("image/jpeg", "image/png", "image/webp")
            )
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
    }

    fun persistUriReadPermission(uri: Uri, flags: Int) {
        val takeFlags = flags and Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                if (takeFlags != 0) takeFlags else Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
            // Algunos proveedores no requieren permiso persistente; igualmente guardamos copia optimizada local
        }
    }

    /**
     * Busca imágenes JPG/JPEG/PNG/WebP en almacenamiento del televisor, USB montados y árboles SAF.
     * Ejecutar siempre en hilo secundario.
     */
    fun scanAccessibleImages(): List<WallpaperImageItem> {
        val locations = StorageAccessHelper.getAvailableLocations(context)
        val seenIds = HashSet<String>()
        val results = mutableListOf<WallpaperImageItem>()

        for (loc in locations) {
            if (results.size >= MAX_DISCOVERED_IMAGES) break
            if (loc.treeUri != null) {
                val rootId = try {
                    DocumentsContract.getTreeDocumentId(loc.treeUri)
                } catch (_: Exception) {
                    continue
                }
                scanSafForImages(loc.treeUri, rootId, loc.label, 0, seenIds, results)
            } else {
                val dir = loc.directory ?: continue
                if (!PathSafetyGuard.isSafeUserDirectory(dir)) continue
                scanDirForImages(dir, loc.label, 0, seenIds, results)
            }
        }

        return results.sortedByDescending { it.lastModifiedMs }
    }

    fun loadThumbnail(item: WallpaperImageItem): Bitmap? {
        thumbnailCache.get(item.id)?.let { return it }
        val decoded = decodeSampled(
            file = item.file,
            uri = item.uri,
            reqWidth = THUMB_WIDTH,
            reqHeight = THUMB_HEIGHT
        )
        if (decoded != null) {
            thumbnailCache.put(item.id, decoded)
        }
        return decoded
    }

    fun loadPreviewBitmap(file: File?, uri: Uri?): Bitmap? {
        return decodeSampled(
            file = file,
            uri = uri,
            reqWidth = PREVIEW_WIDTH,
            reqHeight = PREVIEW_HEIGHT
        )
    }

    /**
     * Genera y guarda una copia optimizada (máx. 1280x720) en almacenamiento interno privado de la app
     * para garantizar arranque rápido, bajo consumo de RAM y disponibilidad incluso si se desconecta un USB.
     */
    fun applyWallpaper(
        file: File?,
        uri: Uri?,
        sourceIdentifier: String?,
        panelTransparencyPercent: Int,
        scrimDarknessPercent: Int
    ): Boolean {
        val currentConfig = customizationPreferences.loadConfig()

        // Si solo se ajustan transparencias sobre un fondo ya guardado
        if (file == null && uri == null) {
            customizationPreferences.saveConfig(
                currentConfig.copy(
                    panelTransparencyPercent = panelTransparencyPercent,
                    scrimDarknessPercent = scrimDarknessPercent
                )
            )
            return true
        }

        val optimized = decodeSampled(
            file = file,
            uri = uri,
            reqWidth = TARGET_TV_WIDTH,
            reqHeight = TARGET_TV_HEIGHT
        ) ?: return false

        val scaled = scaleDownIfNeeded(optimized, TARGET_TV_WIDTH, TARGET_TV_HEIGHT)
        if (scaled !== optimized) {
            optimized.recycle()
        }

        val targetFile = getActiveWallpaperFile()
        targetFile.parentFile?.mkdirs()

        val savedOk = try {
            FileOutputStream(targetFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 86, out)
            }
        } catch (_: Exception) {
            false
        }

        if (!savedOk) {
            scaled.recycle()
            return false
        }

        synchronized(ACTIVE_CACHE_LOCK) {
            cachedActiveWallpaper = scaled
            cachedActiveTimestamp = targetFile.lastModified()
        }

        customizationPreferences.saveConfig(
            currentConfig.copy(
                wallpaperSource = sourceIdentifier ?: file?.absolutePath ?: uri?.toString(),
                hasCustomWallpaper = true,
                panelTransparencyPercent = panelTransparencyPercent,
                scrimDarknessPercent = scrimDarknessPercent
            )
        )
        return true
    }

    fun loadActiveWallpaperBitmap(): Bitmap? {
        val config = customizationPreferences.loadConfig()
        if (!config.hasCustomWallpaper) return null

        val targetFile = getActiveWallpaperFile()
        if (!targetFile.exists() || targetFile.length() <= 0L) return null

        val modTime = targetFile.lastModified()
        synchronized(ACTIVE_CACHE_LOCK) {
            val cached = cachedActiveWallpaper
            if (cached != null && !cached.isRecycled && cachedActiveTimestamp == modTime) {
                return cached
            }
        }

        val decoded = decodeSampled(
            file = targetFile,
            uri = null,
            reqWidth = TARGET_TV_WIDTH,
            reqHeight = TARGET_TV_HEIGHT
        ) ?: return null

        synchronized(ACTIVE_CACHE_LOCK) {
            cachedActiveWallpaper = decoded
            cachedActiveTimestamp = modTime
        }
        return decoded
    }

    fun restoreDefaultTheme() {
        val targetFile = getActiveWallpaperFile()
        if (targetFile.exists()) {
            try {
                targetFile.delete()
            } catch (_: Exception) {
                // Ignorar error de borrado de archivo temporal
            }
        }
        clearActiveWallpaperCache()
        customizationPreferences.resetWallpaperToDefault()
    }

    fun clearThumbnailCache() {
        thumbnailCache.evictAll()
    }

    private fun getActiveWallpaperFile(): File {
        return File(File(context.filesDir, WALLPAPER_DIR), ACTIVE_WALLPAPER_FILE)
    }

    private fun scanDirForImages(
        dir: File,
        rootLabel: String,
        depth: Int,
        seenIds: MutableSet<String>,
        output: MutableList<WallpaperImageItem>
    ) {
        if (depth > MAX_SCAN_DEPTH || output.size >= MAX_DISCOVERED_IMAGES) return
        if (!PathSafetyGuard.isSafeUserDirectory(dir)) return

        val children = try {
            dir.listFiles()
        } catch (_: SecurityException) {
            null
        } ?: return

        for (child in children) {
            if (output.size >= MAX_DISCOVERED_IMAGES) break
            if (!PathSafetyGuard.isSafeUserDirectory(child)) continue

            if (child.isDirectory) {
                if (child.name.startsWith(".") || child.name.equals("Android", ignoreCase = true)) {
                    continue
                }
                scanDirForImages(child, rootLabel, depth + 1, seenIds, output)
            } else if (isSupportedImageName(child.name)) {
                val canonical = try {
                    child.canonicalPath
                } catch (_: Exception) {
                    child.absolutePath
                }
                if (!seenIds.add(canonical)) continue
                val size = child.length().coerceAtLeast(0L)
                if (size <= 0L) continue

                val parentName = child.parentFile?.name?.takeIf { it.isNotBlank() }
                val source = if (parentName != null && !parentName.equals(rootLabel, ignoreCase = true)) {
                    "$rootLabel / $parentName"
                } else {
                    rootLabel
                }

                output.add(
                    WallpaperImageItem(
                        id = canonical,
                        name = child.name,
                        sourceLabel = source,
                        sizeBytes = size,
                        lastModifiedMs = child.lastModified(),
                        file = child
                    )
                )
            }
        }
    }

    private fun scanSafForImages(
        treeUri: Uri,
        parentDocId: String,
        rootLabel: String,
        depth: Int,
        seenIds: MutableSet<String>,
        output: MutableList<WallpaperImageItem>
    ) {
        if (depth > 2 || output.size >= MAX_DISCOVERED_IMAGES) return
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

                while (cursor.moveToNext() && output.size < MAX_DISCOVERED_IMAGES) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: continue else continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        scanSafForImages(treeUri, docId, rootLabel, depth + 1, seenIds, output)
                    } else if (isSupportedImageName(name)) {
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
                                WallpaperImageItem(
                                    id = docUri.toString(),
                                    name = name,
                                    sourceLabel = rootLabel,
                                    sizeBytes = size,
                                    lastModifiedMs = mod,
                                    uri = docUri
                                )
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Ignorar árbol SAF inaccesible
        }
    }

    private fun decodeSampled(
        file: File?,
        uri: Uri?,
        reqWidth: Int,
        reqHeight: Int
    ): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (file != null) {
                BitmapFactory.decodeFile(file.absolutePath, bounds)
            } else if (uri != null) {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
            } else {
                return null
            }

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val options = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, reqWidth, reqHeight)
                // RGB_565 reduce a la mitad la RAM en imágenes de fondo opacas (1280x720 ≈ 1.8 MB)
                inPreferredConfig = Bitmap.Config.RGB_565
            }

            if (file != null) {
                BitmapFactory.decodeFile(file.absolutePath, options)
            } else if (uri != null) {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, options)
                }
            } else {
                null
            }
        } catch (_: OutOfMemoryError) {
            thumbnailCache.evictAll()
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun calculateInSampleSize(
        width: Int,
        height: Int,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxWidth: Int, maxHeight: Int): Bitmap {
        if (source.width <= maxWidth && source.height <= maxHeight) return source
        val ratio = minOf(
            maxWidth.toFloat() / source.width.toFloat(),
            maxHeight.toFloat() / source.height.toFloat()
        )
        val targetW = (source.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    private fun isSupportedImageName(name: String): Boolean {
        val ext = FileFormatters.extractExtension(name).lowercase(Locale.ROOT)
        return ext == "jpg" || ext == "jpeg" || ext == "png" || ext == "webp"
    }

    companion object {
        private const val WALLPAPER_DIR = "wallpapers"
        private const val ACTIVE_WALLPAPER_FILE = "active_wallpaper.jpg"
        private const val TARGET_TV_WIDTH = 1280
        private const val TARGET_TV_HEIGHT = 720
        private const val PREVIEW_WIDTH = 640
        private const val PREVIEW_HEIGHT = 360
        private const val THUMB_WIDTH = 240
        private const val THUMB_HEIGHT = 135
        private const val MAX_THUMBNAILS = 24
        private const val MAX_SCAN_DEPTH = 3
        private const val MAX_DISCOVERED_IMAGES = 100

        private val ACTIVE_CACHE_LOCK = Any()
        private var cachedActiveWallpaper: Bitmap? = null
        private var cachedActiveTimestamp: Long = 0L

        fun clearActiveWallpaperCache() {
            synchronized(ACTIVE_CACHE_LOCK) {
                cachedActiveWallpaper = null
                cachedActiveTimestamp = 0L
            }
        }
    }
}
