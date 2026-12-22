package com.jvccleantv.launcher.apk

import android.net.Uri
import java.io.File

/**
 * Representa un archivo .apk detectado en ubicaciones accesibles y sus metadatos inspeccionados.
 */
data class ApkItem(
    val id: String,
    val fileName: String,
    val displayLocation: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val file: File? = null,
    val documentUri: Uri? = null,
    val appName: String? = null,
    val packageName: String? = null,
    val versionName: String? = null,
    val versionCode: Long? = null,
    val minSdkVersion: Int? = null,
    val isValidApk: Boolean = false,
    val isCompatibleWithDevice: Boolean = false
)
