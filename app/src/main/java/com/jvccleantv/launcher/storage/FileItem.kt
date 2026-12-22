package com.jvccleantv.launcher.storage

import android.net.Uri
import java.io.File

/**
 * Representa un archivo o carpeta accesible mediante sistema de archivos compartido o SAF.
 */
data class FileItem(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val extension: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String,
    val file: File? = null,
    val documentUri: Uri? = null,
    val documentId: String? = null,
    val parentTreeUri: Uri? = null,
    val canWrite: Boolean = true
) {
    val isApk: Boolean
        get() = !isDirectory && extension.equals("apk", ignoreCase = true)
}

enum class FileSortOrder {
    NAME_ASC,
    SIZE_DESC,
    DATE_DESC
}
