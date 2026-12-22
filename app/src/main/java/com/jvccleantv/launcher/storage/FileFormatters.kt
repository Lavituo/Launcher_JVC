package com.jvccleantv.launcher.storage

import android.webkit.MimeTypeMap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Utilidades ligeras de formato para tamaños, fechas y tipos MIME.
 * Sin dependencias externas ni asignaciones innecesarias.
 */
object FileFormatters {

    private const val KB = 1024.0
    private const val MB = KB * 1024.0
    private const val GB = MB * 1024.0

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "--"
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / KB)
            bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / MB)
            else -> String.format(Locale.US, "%.2f GB", bytes / GB)
        }
    }

    fun formatDate(timestampMs: Long): String {
        if (timestampMs <= 0L) return "--"
        val formatter = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        return formatter.format(Date(timestampMs))
    }

    fun extractExtension(fileName: String): String {
        val dotIndex = fileName.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex >= fileName.length - 1) return ""
        return fileName.substring(dotIndex + 1).lowercase(Locale.ROOT)
    }

    fun guessMimeType(fileName: String, isDirectory: Boolean): String {
        if (isDirectory) return "vnd.android.document/directory"
        val ext = extractExtension(fileName)
        if (ext == "apk") return "application/vnd.android.package-archive"
        if (ext.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }
}
