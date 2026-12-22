package com.jvccleantv.launcher.wallpaper

import android.net.Uri
import java.io.File

/**
 * Representa una imagen candidata (JPG, JPEG, PNG o WebP) accesible en TV o USB.
 */
data class WallpaperImageItem(
    val id: String,
    val name: String,
    val sourceLabel: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val file: File? = null,
    val uri: Uri? = null
)
