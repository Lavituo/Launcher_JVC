package com.jvccleantv.launcher.apk

import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.Window
import android.widget.Toast
import com.jvccleantv.launcher.R
import com.jvccleantv.launcher.databinding.DialogConfirmDeleteBinding
import com.jvccleantv.launcher.storage.StorageAccessHelper
import java.io.File

/**
 * Lanzador oficial del instalador de paquetes de Android para archivos APK.
 * Nunca instala silenciosamente ni elude confirmaciones de seguridad de Android 11.
 */
object ApkInstaller {

    const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    fun canRequestPackageInstalls(context: Context): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun buildUnknownSourcesIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
    }

    /**
     * Inicia el instalador oficial de Android usando FileProvider (content://) o URI SAF.
     * Si falta autorización de fuentes desconocidas, muestra una explicación clara al usuario.
     */
    fun requestInstall(activity: Activity, file: File?, documentUri: Uri?) {
        if (!canRequestPackageInstalls(activity)) {
            showPermissionExplanationDialog(activity)
            return
        }

        val contentUri = when {
            file != null -> StorageAccessHelper.getFileContentUri(activity, file)
            documentUri != null -> documentUri
            else -> null
        }

        if (contentUri == null) {
            Toast.makeText(activity, R.string.apk_install_launch_error, Toast.LENGTH_SHORT).show()
            return
        }

        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        try {
            activity.startActivity(installIntent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.apk_install_launch_error, Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(activity, R.string.apk_install_launch_error, Toast.LENGTH_LONG).show()
        }
    }

    fun showPermissionExplanationDialog(activity: Activity) {
        val dialog = Dialog(activity, R.style.Theme_JvcCleanTv_Dialog)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val binding = DialogConfirmDeleteBinding.inflate(activity.layoutInflater)
        dialog.setContentView(binding.root)

        binding.tvConfirmTitle.setText(R.string.apk_perm_dialog_title)
        binding.tvConfirmBody.setText(R.string.apk_perm_dialog_body)
        binding.btnConfirmCancel.setText(R.string.files_dialog_cancel)
        binding.btnConfirmDelete.setText(R.string.apk_perm_dialog_open)
        binding.btnConfirmDelete.setBackgroundResource(R.drawable.bg_top_pill)
        binding.btnConfirmDelete.setTextColor(activity.getColor(R.color.accent_gold))

        binding.btnConfirmCancel.setOnClickListener { dialog.dismiss() }
        binding.btnConfirmDelete.setOnClickListener {
            dialog.dismiss()
            try {
                activity.startActivity(buildUnknownSourcesIntent(activity))
            } catch (_: ActivityNotFoundException) {
                try {
                    activity.startActivity(Intent(Settings.ACTION_SETTINGS))
                } catch (_: Exception) {
                    Toast.makeText(
                        activity,
                        R.string.feedback_intent_unavailable,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        dialog.setOnShowListener {
            binding.btnConfirmDelete.requestFocus()
        }
        dialog.show()
    }
}
