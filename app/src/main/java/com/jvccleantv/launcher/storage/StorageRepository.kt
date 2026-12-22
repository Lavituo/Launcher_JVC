package com.jvccleantv.launcher.storage

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import com.jvccleantv.launcher.R
import java.io.File
import java.util.Locale

/**
 * Repositorio de diagnóstico de almacenamiento mediante StatFs y limpieza manual selectiva.
 * Solo analiza almacenamiento compartido y USB accesibles; nunca toca cachés privadas ni particiones de sistema.
 */
class StorageRepository(private val context: Context) {

    data class VolumeStats(
        val label: String,
        val totalBytes: Long,
        val usedBytes: Long,
        val freeBytes: Long,
        val usedPercent: Int
    )

    data class StorageOverview(
        val internal: VolumeStats,
        val usbVolumes: List<VolumeStats>
    )

    data class CleanupCandidate(
        val id: String,
        val name: String,
        val folderLabel: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
        val file: File
    )

    data class CleanupSnapshot(
        val largeFiles: List<CleanupCandidate>,
        val apkFiles: List<CleanupCandidate>,
        val oldFiles: List<CleanupCandidate>
    )

    data class BatchDeleteResult(
        val deletedCount: Int,
        val requestedCount: Int,
        val freedBytes: Long
    )

    fun readStorageOverview(): StorageOverview {
        val internalDir = Environment.getDataDirectory()
        val internalStats = readStatFs(
            label = context.getString(R.string.storage_section_internal),
            dir = internalDir
        )

        val usbList = mutableListOf<VolumeStats>()
        val storageManager = context.getSystemService(StorageManager::class.java)
        storageManager?.storageVolumes.orEmpty().forEach { volume ->
            if (volume.isRemovable && volume.state == Environment.MEDIA_MOUNTED) {
                val dir = volume.directory
                if (dir != null && dir.exists()) {
                    val label = volume.getDescription(context)?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.location_usb_default)
                    usbList.add(readStatFs(label, dir))
                }
            }
        }

        return StorageOverview(
            internal = internalStats,
            usbVolumes = usbList
        )
    }

    fun scanCleanupCandidates(): CleanupSnapshot {
        val roots = StorageAccessHelper.getAvailableLocations(context)
            .mapNotNull { loc -> loc.directory?.let { loc.label to it } }
            .distinctBy { (_, dir) ->
                try {
                    dir.canonicalPath
                } catch (_: Exception) {
                    dir.absolutePath
                }
            }

        val seenPaths = HashSet<String>()
        val allFiles = mutableListOf<CleanupCandidate>()
        for ((rootLabel, dir) in roots) {
            if (!PathSafetyGuard.isSafeUserDirectory(dir)) continue
            collectUserFiles(
                dir = dir,
                rootLabel = rootLabel,
                depth = 0,
                seenPaths = seenPaths,
                output = allFiles
            )
        }

        val now = System.currentTimeMillis()
        val oldCutoff = now - OLD_FILE_AGE_MS

        val largeFiles = allFiles
            .filter { it.sizeBytes >= LARGE_FILE_THRESHOLD_BYTES }
            .sortedByDescending { it.sizeBytes }
            .take(MAX_RESULTS_PER_CATEGORY)

        val apkFiles = allFiles
            .filter { it.name.lowercase(Locale.ROOT).endsWith(".apk") }
            .sortedByDescending { it.lastModifiedMs }
            .take(MAX_RESULTS_PER_CATEGORY)

        val oldFiles = allFiles
            .filter { it.lastModifiedMs in 1L until oldCutoff }
            .sortedByDescending { it.sizeBytes }
            .take(MAX_RESULTS_PER_CATEGORY)

        return CleanupSnapshot(
            largeFiles = largeFiles,
            apkFiles = apkFiles,
            oldFiles = oldFiles
        )
    }

    /**
     * Elimina únicamente los archivos explícitamente seleccionados por el usuario.
     */
    fun deleteSelectedFiles(candidates: Collection<CleanupCandidate>): BatchDeleteResult {
        var deleted = 0
        var freed = 0L
        for (item in candidates) {
            val file = item.file
            if (!PathSafetyGuard.isSafeUserDirectory(file) || file.isDirectory) continue
            val sizeBefore = file.length().coerceAtLeast(0L)
            val ok = try {
                file.delete()
            } catch (_: SecurityException) {
                false
            }
            if (ok) {
                deleted++
                freed += sizeBefore
            }
        }
        return BatchDeleteResult(
            deletedCount = deleted,
            requestedCount = candidates.size,
            freedBytes = freed
        )
    }

    private fun readStatFs(label: String, dir: File): VolumeStats {
        return try {
            val stat = StatFs(dir.absolutePath)
            val total = stat.totalBytes.coerceAtLeast(0L)
            val free = stat.availableBytes.coerceAtLeast(0L)
            val used = (total - free).coerceAtLeast(0L)
            val percent = if (total > 0L) {
                ((used * 100.0) / total).toInt().coerceIn(0, 100)
            } else {
                0
            }
            VolumeStats(
                label = label,
                totalBytes = total,
                usedBytes = used,
                freeBytes = free,
                usedPercent = percent
            )
        } catch (_: Exception) {
            VolumeStats(label, 0L, 0L, 0L, 0)
        }
    }

    private fun collectUserFiles(
        dir: File,
        rootLabel: String,
        depth: Int,
        seenPaths: MutableSet<String>,
        output: MutableList<CleanupCandidate>
    ) {
        if (depth > MAX_SCAN_DEPTH || output.size >= MAX_SCANNED_FILES) return
        if (!PathSafetyGuard.isSafeUserDirectory(dir)) return

        val children = try {
            dir.listFiles()
        } catch (_: SecurityException) {
            null
        } ?: return

        for (child in children) {
            if (output.size >= MAX_SCANNED_FILES) break
            if (!PathSafetyGuard.isSafeUserDirectory(child)) continue

            if (child.isDirectory) {
                if (child.name.startsWith(".") || child.name.equals("Android", ignoreCase = true)) {
                    continue
                }
                collectUserFiles(child, rootLabel, depth + 1, seenPaths, output)
            } else {
                val canonical = try {
                    child.canonicalPath
                } catch (_: Exception) {
                    child.absolutePath
                }
                if (!seenPaths.add(canonical)) continue

                val parentName = child.parentFile?.name?.takeIf { it.isNotBlank() }
                val folderLabel = if (parentName != null && !parentName.equals(rootLabel, ignoreCase = true)) {
                    "$rootLabel / $parentName"
                } else {
                    rootLabel
                }
                output.add(
                    CleanupCandidate(
                        id = canonical,
                        name = child.name,
                        folderLabel = folderLabel,
                        sizeBytes = child.length().coerceAtLeast(0L),
                        lastModifiedMs = child.lastModified(),
                        file = child
                    )
                )
            }
        }
    }

    private companion object {
        const val LARGE_FILE_THRESHOLD_BYTES = 20L * 1024L * 1024L // 20 MB
        const val OLD_FILE_AGE_MS = 30L * 24L * 60L * 60L * 1000L // 30 días
        const val MAX_SCAN_DEPTH = 4
        const val MAX_SCANNED_FILES = 600
        const val MAX_RESULTS_PER_CATEGORY = 60
    }
}
