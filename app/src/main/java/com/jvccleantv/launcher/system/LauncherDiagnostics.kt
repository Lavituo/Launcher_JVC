package com.jvccleantv.launcher.system

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.view.WindowManager
import com.jvccleantv.launcher.storage.FileFormatters
import java.util.Locale

/**
 * Lecturas locales de solo consulta sobre el dispositivo, el rol HOME y PackageManager.
 * No abre conexiones de red ni mantiene procesos en segundo plano.
 */
object LauncherDiagnostics {

    data class DeviceSnapshot(
        val systemSummary: String,
        val abiSummary: String,
        val displaySummary: String,
        val ramSummary: String
    )

    data class PackageDiscoverySummary(
        val leanbackAppCount: Int,
        val standardAppCount: Int,
        val homeLauncherCount: Int
    )

    data class HomeSystemSummary(
        val modelName: String,
        val androidVersion: String,
        val totalRamFormatted: String,
        val storageUsedPercent: Int,
        val storageUsedText: String,
        val storageFreeText: String
    )

    fun readHomeSystemSummary(context: Context): HomeSystemSummary {
        val model = Build.MODEL?.trim().takeIf { !it.isNullOrEmpty() } ?: Build.DEVICE
        val androidRelease = Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString()

        val activityManager = context.getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val totalRamGb = memInfo.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0)
        val totalRamFormatted = String.format(Locale.US, "%.1f GB", totalRamGb)

        var usedPercent = 0
        var freeBytes = 0L
        try {
            val stat = StatFs(Environment.getDataDirectory().absolutePath)
            val total = stat.totalBytes.coerceAtLeast(0L)
            freeBytes = stat.availableBytes.coerceAtLeast(0L)
            val used = (total - freeBytes).coerceAtLeast(0L)
            usedPercent = if (total > 0L) {
                ((used * 100.0) / total).toInt().coerceIn(0, 100)
            } else {
                0
            }
        } catch (_: Exception) {
            usedPercent = 0
            freeBytes = 0L
        }

        return HomeSystemSummary(
            modelName = model,
            androidVersion = androidRelease,
            totalRamFormatted = totalRamFormatted,
            storageUsedPercent = usedPercent,
            storageUsedText = "$usedPercent% usado",
            storageFreeText = "${FileFormatters.formatBytes(freeBytes)} disp."
        )
    }

    fun isDefaultHomeLauncher(context: Context): Boolean {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
        }
        val resolveInfo = resolveActivityCompat(
            context.packageManager,
            homeIntent,
            PackageManager.MATCH_DEFAULT_ONLY
        )
        return resolveInfo?.activityInfo?.packageName == context.packageName
    }

    fun readDeviceSnapshot(context: Context): DeviceSnapshot {
        val systemSummary = "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}"
        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "Desconocida"

        val windowManager = context.getSystemService(WindowManager::class.java)
        val bounds = windowManager.currentWindowMetrics.bounds
        val dpi = context.resources.displayMetrics.densityDpi
        val displaySummary = "${bounds.width()} × ${bounds.height()} · $dpi dpi"

        val activityManager = context.getSystemService(ActivityManager::class.java)
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val availMb = memInfo.availMem / BYTES_PER_MIB
        val totalMb = memInfo.totalMem / BYTES_PER_MIB
        val ramSummary = "$availMb / $totalMb MB disp."

        return DeviceSnapshot(
            systemSummary = systemSummary,
            abiSummary = primaryAbi,
            displaySummary = displaySummary,
            ramSummary = ramSummary
        )
    }

    fun discoverInstalledPackages(context: Context): PackageDiscoverySummary {
        val pm = context.packageManager
        val selfPackage = context.packageName

        val leanbackPackages = queryDistinctPackages(
            pm = pm,
            intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            excludePackage = selfPackage
        )
        val standardPackages = queryDistinctPackages(
            pm = pm,
            intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            excludePackage = selfPackage
        )
        val homePackages = queryDistinctPackages(
            pm = pm,
            intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            excludePackage = null
        )

        return PackageDiscoverySummary(
            leanbackAppCount = leanbackPackages.size,
            standardAppCount = standardPackages.size,
            homeLauncherCount = homePackages.size
        )
    }

    private fun queryDistinctPackages(
        pm: PackageManager,
        intent: Intent,
        excludePackage: String?
    ): Set<String> {
        val resolved = queryIntentActivitiesCompat(pm, intent, 0)
        return resolved.mapNotNull { info ->
            val pkg = info.activityInfo?.packageName
            if (pkg != null && pkg != excludePackage) pkg else null
        }.toSet()
    }

    private fun resolveActivityCompat(
        pm: PackageManager,
        intent: Intent,
        flags: Int
    ): ResolveInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, flags)
        }
    }

    private fun queryIntentActivitiesCompat(
        pm: PackageManager,
        intent: Intent,
        flags: Int
    ): List<ResolveInfo> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, flags)
        }
    }

    private const val BYTES_PER_MIB = 1024L * 1024L
}
