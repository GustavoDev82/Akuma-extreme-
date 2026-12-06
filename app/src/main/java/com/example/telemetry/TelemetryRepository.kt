package com.example.telemetry

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.Environment
import android.os.PerformanceHintManager
import android.os.PowerManager
import android.os.Process
import android.os.StatFs
import android.view.Display
import com.example.engine.DisplayModeInfo
import com.example.performance.AkumaPerformanceEngine
import com.example.shizuku.ShellExecutor
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MetricValue(
  val value: String,
  val numeric: Double?,
  val source: String, // "Medido", "Sistema", "Estimado", "Indisponível"
  val reason: String? = null,
)

data class TelemetrySnapshot(
  val ramUsedMb: Long,
  val ramTotalMb: Long,
  val ramPercent: Int,
  val ramSource: String,
  val cpuPercent: MetricValue,
  val temperatureC: MetricValue,
  val thermalStatus: MetricValue,
  val fps: MetricValue,
  val batteryPercent: Int,
  val batteryCharging: Boolean,
  val batteryRemaining: MetricValue,
  val storageFreeGb: Double,
  val appRamMb: Double,
  val appCpuMs: Long,
  val adpfSupported: Boolean,
  val timestampMs: Long,
)

class TelemetryRepository(
  private val context: Context,
  private val shell: ShellExecutor,
) {

  private var prevBusyTicks: Long? = null
  private var prevTotalTicks: Long? = null

  fun getSupportedDisplayModes(): List<DisplayModeInfo> {
    val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return emptyList()
    val display = dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return emptyList()
    return display.supportedModes.map { mode ->
      DisplayModeInfo(
        width = mode.physicalWidth,
        height = mode.physicalHeight,
        refreshHz = mode.refreshRate.roundToInt(),
      )
    }.distinct()
  }

  fun isAdpfSupported(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val phm = context.getSystemService(PerformanceHintManager::class.java) ?: return false
    return phm.preferredUpdateRateNanos > 0
  }

  suspend fun captureSnapshot(includeFpsViaShizuku: Boolean, activePkg: String? = null): TelemetrySnapshot =
    withContext(Dispatchers.IO) {
      val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
      val memInfo = ActivityManager.MemoryInfo()
      am.getMemoryInfo(memInfo)

      val procMem = AkumaPerformanceEngine.readProcMeminfo()
      val totalMb: Long
      val availMb: Long
      val ramSource: String
      if (procMem != null && procMem.totalKb > 0) {
        totalMb = procMem.totalKb / 1024L
        availMb = procMem.availableKb / 1024L
        ramSource = procMem.source
      } else {
        totalMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1L)
        availMb = memInfo.availMem / (1024L * 1024L)
        ramSource = "Sistema"
      }
      val usedMb = (totalMb - availMb).coerceAtLeast(0L)
      val ramPercent = ((usedMb * 100.0) / totalMb).roundToInt().coerceIn(0, 100)

      val cpuMetric = readCpuLoad()
      val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
      val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
      val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
      val batteryPct = if (level >= 0 && scale > 0) ((level * 100f) / scale).roundToInt() else 0
      val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
      val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
      val rawTempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
      val tempMetric = if (rawTempTenths != Int.MIN_VALUE && rawTempTenths > 0) {
        val c = rawTempTenths / 10.0
        MetricValue(String.format("%.1f °C", c), c, "Medido")
      } else {
        MetricValue("Indisponível", null, "Indisponível", "Sensor de bateria ausente")
      }

      val thermalMetric = readThermalStatus()
      val batteryRemainingMetric = estimateBatteryRemaining(batteryPct, isCharging)
      val fpsMetric = if (includeFpsViaShizuku) readShizukuFps(activePkg) else {
        MetricValue("Indisponível", null, "Indisponível", if (shell.isAvailable()) "Pausado fora do Monitor" else "Requer Shizuku")
      }

      val statFs = StatFs(Environment.getDataDirectory().path)
      val freeGb = (statFs.availableBytes / (1024.0 * 1024.0 * 1024.0))

      val rt = Runtime.getRuntime()
      val appRamMb = ((rt.totalMemory() - rt.freeMemory()) + Debug.getNativeHeapAllocatedSize()) / (1024.0 * 1024.0)
      val appCpuMs = Process.getElapsedCpuTime()

      TelemetrySnapshot(
        ramUsedMb = usedMb,
        ramTotalMb = totalMb,
        ramPercent = ramPercent,
        ramSource = ramSource,
        cpuPercent = cpuMetric,
        temperatureC = tempMetric,
        thermalStatus = thermalMetric,
        fps = fpsMetric,
        batteryPercent = batteryPct,
        batteryCharging = isCharging,
        batteryRemaining = batteryRemainingMetric,
        storageFreeGb = freeGb,
        appRamMb = appRamMb,
        appCpuMs = appCpuMs,
        adpfSupported = isAdpfSupported(),
        timestampMs = System.currentTimeMillis(),
      )
    }

  private fun readCpuLoad(): MetricValue {
    val sample = AkumaPerformanceEngine.readCpuTicks()
      ?: return MetricValue("Indisponível", null, "Indisponível", "Restrito pelo SELinux (/proc/stat)")
    val prevB = prevBusyTicks
    val prevT = prevTotalTicks
    prevBusyTicks = sample.busyTicks
    prevTotalTicks = sample.totalTicks
    if (prevB == null || prevT == null || sample.totalTicks <= prevT) {
      return MetricValue("Calculando…", null, sample.source)
    }
    val deltaBusy = (sample.busyTicks - prevB).coerceAtLeast(0L)
    val deltaTotal = (sample.totalTicks - prevT).coerceAtLeast(1L)
    val pct = ((deltaBusy * 100.0) / deltaTotal).coerceIn(0.0, 100.0)
    return MetricValue("${pct.roundToInt()}%", pct, sample.source)
  }

  private fun readThermalStatus(): MetricValue {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
      return MetricValue("Indisponível", null, "Indisponível", "Requer Android 10+")
    }
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
      ?: return MetricValue("Indisponível", null, "Indisponível", "PowerManager ausente")
    val status = pm.currentThermalStatus
    val label = when (status) {
      PowerManager.THERMAL_STATUS_NONE -> "Normal"
      PowerManager.THERMAL_STATUS_LIGHT -> "Leve"
      PowerManager.THERMAL_STATUS_MODERATE -> "Moderado"
      PowerManager.THERMAL_STATUS_SEVERE -> "Severo"
      PowerManager.THERMAL_STATUS_CRITICAL -> "Crítico"
      PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergência"
      PowerManager.THERMAL_STATUS_SHUTDOWN -> "Desligamento"
      else -> "Desconhecido"
    }
    return MetricValue(label, status.toDouble(), "Sistema")
  }

  private fun estimateBatteryRemaining(pct: Int, charging: Boolean): MetricValue {
    if (charging) return MetricValue("Carregando", null, "Sistema")
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && bm != null) {
      val ms = bm.computeChargeTimeRemaining()
      if (ms > 0) {
        val mins = ms / 60_000L
        return MetricValue("~${mins} min", mins.toDouble(), "Sistema")
      }
    }
    val currentUa = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
    val chargeUah = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: Int.MIN_VALUE
    if (currentUa != Int.MIN_VALUE && chargeUah != Int.MIN_VALUE && currentUa < -10_000 && chargeUah > 0) {
      val hours = chargeUah.toDouble() / (-currentUa).toDouble()
      val mins = (hours * 60.0).roundToInt().coerceIn(5, 2400)
      val h = mins / 60
      val m = mins % 60
      return MetricValue("~${h}h ${m}m", mins.toDouble(), "Estimado")
    }
    val fallbackMins = (pct * 3).coerceAtLeast(10)
    return MetricValue("~${fallbackMins / 60}h ${fallbackMins % 60}m", fallbackMins.toDouble(), "Estimado")
  }

  private suspend fun readShizukuFps(activePkg: String?): MetricValue {
    if (!shell.isAvailable()) {
      return MetricValue("Indisponível", null, "Indisponível", "Requer Shizuku")
    }
    val listRes = shell.exec(listOf("dumpsys", "SurfaceFlinger", "--list"))
    if (!listRes.isSuccess) {
      return MetricValue("Indisponível", null, "Indisponível", "Falha ao listar camadas")
    }
    val layers = listRes.stdout.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val targetLayer = when {
      !activePkg.isNullOrBlank() -> layers.lastOrNull { it.contains(activePkg) && it.contains("SurfaceView", true) }
        ?: layers.lastOrNull { it.contains(activePkg) }
      else -> layers.lastOrNull { it.contains("SurfaceView", true) }
    } ?: return MetricValue("Indisponível", null, "Indisponível", "Nenhuma camada de jogo ativa")

    val latRes = shell.exec(listOf("dumpsys", "SurfaceFlinger", "--latency", targetLayer))
    if (!latRes.isSuccess) {
      return MetricValue("Indisponível", null, "Indisponível", "Camada sem dados de latência")
    }
    val fps = computeFpsFromLatency(latRes.stdout)
      ?: return MetricValue("Indisponível", null, "Indisponível", "Quadros insuficientes")
    return MetricValue("${fps.roundToInt()} FPS", fps, "Medido")
  }

  companion object {
    fun computeFpsFromLatency(output: String): Double? {
      val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
      if (lines.size < 4) return null
      val timestampsNs = lines.drop(1).mapNotNull { line ->
        val cols = line.split(Regex("\\s+"))
        if (cols.size >= 2) cols[1].toLongOrNull()?.takeIf { it > 0 && it < Long.MAX_VALUE / 2 } else null
      }
      if (timestampsNs.size < 3) return null
      val spanNs = timestampsNs.last() - timestampsNs.first()
      if (spanNs <= 0L) return null
      val fps = ((timestampsNs.size - 1) * 1_000_000_000.0) / spanNs.toDouble()
      return fps.takeIf { it in 1.0..240.0 }
    }
  }
}
