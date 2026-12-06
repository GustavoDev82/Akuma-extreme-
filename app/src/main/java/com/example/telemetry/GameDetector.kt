package com.example.telemetry

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process

data class DetectedGame(
  val pkg: String,
  val label: String,
  val categoryDetected: Boolean,
)

class GameDetector(private val context: Context) {

  fun listInstalledGames(): List<DetectedGame> {
    val pm = context.packageManager
    val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
    } else {
      @Suppress("DEPRECATION")
      pm.getInstalledApplications(0)
    }

    return apps.asSequence()
      .filter { app ->
        val isGameCategory = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
          app.category == ApplicationInfo.CATEGORY_GAME
        @Suppress("DEPRECATION")
        val hasGameFlag = (app.flags and ApplicationInfo.FLAG_IS_GAME) != 0
        val hasLauncher = pm.getLaunchIntentForPackage(app.packageName) != null
        hasLauncher && (isGameCategory || hasGameFlag)
      }
      .map { app ->
        DetectedGame(
          pkg = app.packageName,
          label = pm.getApplicationLabel(app).toString(),
          categoryDetected = true,
        )
      }
      .sortedBy { it.label.lowercase() }
      .toList()
  }

  fun listLaunchableAppsFallback(): List<DetectedGame> {
    val pm = context.packageManager
    val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
    } else {
      @Suppress("DEPRECATION")
      pm.getInstalledApplications(0)
    }
    return apps.asSequence()
      .filter { app ->
        (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0 &&
          app.packageName != context.packageName &&
          pm.getLaunchIntentForPackage(app.packageName) != null
      }
      .map { app ->
        DetectedGame(
          pkg = app.packageName,
          label = pm.getApplicationLabel(app).toString(),
          categoryDetected = false,
        )
      }
      .sortedBy { it.label.lowercase() }
      .take(40)
      .toList()
  }

  fun hasUsageStatsPermission(): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    } else {
      @Suppress("DEPRECATION")
      appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    }
    return mode == AppOpsManager.MODE_ALLOWED
  }

  fun detectForegroundPackage(): String? {
    if (!hasUsageStatsPermission()) return null
    val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return null
    val now = System.currentTimeMillis()
    val events = usm.queryEvents(now - 10_000L, now)
    var lastPkg: String? = null
    val event = UsageEvents.Event()
    while (events.hasNextEvent()) {
      events.getNextEvent(event)
      if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
        lastPkg = event.packageName
      }
    }
    return lastPkg
  }
}
