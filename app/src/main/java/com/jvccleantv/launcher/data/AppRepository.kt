package com.jvccleantv.launcher.data

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import com.jvccleantv.launcher.model.AppEntry

/**
 * Repositorio encargado del descubrimiento local de aplicaciones lanzables y su inicio seguro.
 * Respeta las restricciones de visibilidad de paquetes de Android 11 (<queries>) y prioriza
 * intents de Android TV (CATEGORY_LEANBACK_LAUNCHER) con respaldo a CATEGORY_LAUNCHER.
 */
class AppRepository(
    private val context: Context,
    val iconCache: AppIconCache = AppIconCache()
) {

    sealed class LaunchResult {
        data object Success : LaunchResult()
        data object NotInstalledOrDisabled : LaunchResult()
        data object NoLaunchActivity : LaunchResult()
        data class Failed(val reason: String?) : LaunchResult()
    }

    data class CatalogSnapshot(
        val allApps: List<AppEntry>,
        val leanbackCount: Int,
        val standardCount: Int
    )

    private data class Candidate(
        val packageName: String,
        val activityName: String,
        val label: String,
        val isLeanback: Boolean,
        val resolveInfo: ResolveInfo
    )

    /**
     * Consulta PackageManager y precarga iconos en memoria.
     * Debe invocarse fuera del hilo principal para mantener la UI fluida en ARMv7.
     */
    fun loadCatalog(favoritePackages: Set<String>): CatalogSnapshot {
        val pm = context.packageManager
        val selfPackage = context.packageName
        val candidates = LinkedHashMap<String, Candidate>()

        val leanbackResolved = queryActivities(
            pm,
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        )
        var leanbackCount = 0
        for (info in leanbackResolved) {
            val candidate = toValidCandidate(pm, info, isLeanback = true, selfPackage = selfPackage)
            if (candidate != null && !candidates.containsKey(candidate.packageName)) {
                candidates[candidate.packageName] = candidate
                leanbackCount++
            }
        }

        val standardResolved = queryActivities(
            pm,
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        )
        var standardCount = 0
        for (info in standardResolved) {
            val pkg = info.activityInfo?.packageName
            if (pkg != null && pkg != selfPackage) {
                standardCount++
            }
            val candidate = toValidCandidate(pm, info, isLeanback = false, selfPackage = selfPackage)
            if (candidate != null && !candidates.containsKey(candidate.packageName)) {
                candidates[candidate.packageName] = candidate
            }
        }

        // Precargar iconos reales en caché acotada durante la tarea en segundo plano
        val apps = candidates.values
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
            .map { candidate ->
                iconCache.getOrLoad(
                    packageManager = pm,
                    packageName = candidate.packageName,
                    activityInfo = candidate.resolveInfo.activityInfo
                )
                AppEntry(
                    packageName = candidate.packageName,
                    activityName = candidate.activityName,
                    label = candidate.label,
                    isLeanback = candidate.isLeanback,
                    isFavorite = favoritePackages.contains(candidate.packageName)
                )
            }

        return CatalogSnapshot(
            allApps = apps,
            leanbackCount = leanbackCount,
            standardCount = standardCount
        )
    }

    /**
     * Inicia la aplicación seleccionada manejando paquetes desinstalados, deshabilitados
     * o sin actividad de lanzamiento sin provocar cierres inesperados.
     */
    fun launchApp(entry: AppEntry): LaunchResult {
        val pm = context.packageManager

        val appEnabled = try {
            getApplicationInfoCompat(pm, entry.packageName).enabled
        } catch (_: PackageManager.NameNotFoundException) {
            iconCache.evict(entry.packageName)
            return LaunchResult.NotInstalledOrDisabled
        } catch (_: Exception) {
            return LaunchResult.NotInstalledOrDisabled
        }

        if (!appEnabled) {
            return LaunchResult.NotInstalledOrDisabled
        }

        val launchIntent = resolveBestLaunchIntent(pm, entry)
            ?: return LaunchResult.NoLaunchActivity

        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        )

        return try {
            context.startActivity(launchIntent)
            LaunchResult.Success
        } catch (_: ActivityNotFoundException) {
            LaunchResult.NoLaunchActivity
        } catch (ex: SecurityException) {
            LaunchResult.Failed(ex.localizedMessage)
        } catch (ex: Exception) {
            LaunchResult.Failed(ex.localizedMessage)
        }
    }

    private fun resolveBestLaunchIntent(pm: PackageManager, entry: AppEntry): Intent? {
        if (entry.isLeanback) {
            pm.getLeanbackLaunchIntentForPackage(entry.packageName)?.let { return it }
        }
        pm.getLaunchIntentForPackage(entry.packageName)?.let { return it }
        pm.getLeanbackLaunchIntentForPackage(entry.packageName)?.let { return it }

        // Respaldo explícito verificado contra PackageManager
        val explicit = Intent(Intent.ACTION_MAIN).apply {
            addCategory(
                if (entry.isLeanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER
            )
            component = ComponentName(entry.packageName, entry.activityName)
        }
        return if (resolveActivityCompat(pm, explicit) != null) explicit else null
    }

    private fun toValidCandidate(
        pm: PackageManager,
        info: ResolveInfo,
        isLeanback: Boolean,
        selfPackage: String
    ): Candidate? {
        val activityInfo = info.activityInfo ?: return null
        val pkg = activityInfo.packageName ?: return null
        if (pkg == selfPackage) return null
        if (!activityInfo.exported || !activityInfo.enabled) return null

        val appInfo = activityInfo.applicationInfo
        if (appInfo != null && !appInfo.enabled) return null

        // Verificar que la app disponga de un intent de lanzamiento real
        val hasLaunchIntent = if (isLeanback) {
            pm.getLeanbackLaunchIntentForPackage(pkg) != null || pm.getLaunchIntentForPackage(pkg) != null
        } else {
            pm.getLaunchIntentForPackage(pkg) != null
        }
        if (!hasLaunchIntent) return null

        val rawLabel = try {
            info.loadLabel(pm)?.toString()?.trim()
        } catch (_: Exception) {
            null
        }
        val label = if (!rawLabel.isNullOrEmpty()) rawLabel else pkg

        return Candidate(
            packageName = pkg,
            activityName = activityInfo.name,
            label = label,
            isLeanback = isLeanback,
            resolveInfo = info
        )
    }

    private fun queryActivities(pm: PackageManager, intent: Intent): List<ResolveInfo> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
    }

    private fun resolveActivityCompat(pm: PackageManager, intent: Intent): ResolveInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, 0)
        }
    }

    private fun getApplicationInfoCompat(pm: PackageManager, packageName: String) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, 0)
        }
}
