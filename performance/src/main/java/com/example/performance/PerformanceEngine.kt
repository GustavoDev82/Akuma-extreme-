package com.example.performance

import java.io.File

internal object NativeBridge {
  val isLoaded: Boolean by lazy {
    try {
      System.loadLibrary("akuma_perf")
      nativeProbe()
    } catch (_: UnsatisfiedLinkError) {
      false
    } catch (_: SecurityException) {
      false
    }
  }

  @JvmStatic external fun nativeProbe(): Boolean

  @JvmStatic external fun nativeReadMeminfo(): LongArray

  @JvmStatic external fun nativeReadCpuTicks(): LongArray

  @JvmStatic external fun nativeRunBenchmark(iterations: Int): LongArray
}

data class ProcMeminfoSample(
  val totalKb: Long,
  val availableKb: Long,
  val freeKb: Long,
  val source: String,
)

data class CpuTicksSample(
  val busyTicks: Long,
  val totalTicks: Long,
  val source: String,
)

data class EngineDiagnosticResult(
  val nativeAvailable: Boolean,
  val activeBackend: String,
  val kotlinDurationNs: Long,
  val nativeDurationNs: Long?,
  val nativeFasterThanKotlin: Boolean,
  val meminfoReadable: Boolean,
  val cpuStatReadable: Boolean,
  val reason: String?,
)

object AkumaPerformanceEngine {

  fun isNativeAvailable(): Boolean = NativeBridge.isLoaded

  fun readProcMeminfo(): ProcMeminfoSample? {
    if (NativeBridge.isLoaded) {
      val arr = NativeBridge.nativeReadMeminfo()
      if (arr.size == 3 && arr[0] > 0) {
        return ProcMeminfoSample(
          totalKb = arr[0],
          availableKb = arr[1],
          freeKb = arr[2],
          source = "Medido",
        )
      }
    }
    return readProcMeminfoKotlin(File("/proc/meminfo"))
  }

  internal fun readProcMeminfoKotlin(file: File): ProcMeminfoSample? {
    if (!file.exists() || !file.canRead()) return null
    return try {
      var total = -1L
      var avail = -1L
      var free = -1L
      file.bufferedReader().useLines { lines ->
        for (line in lines) {
          when {
            line.startsWith("MemTotal:") -> total = extractKb(line)
            line.startsWith("MemAvailable:") -> avail = extractKb(line)
            line.startsWith("MemFree:") -> free = extractKb(line)
          }
          if (total >= 0 && avail >= 0 && free >= 0) break
        }
      }
      if (total > 0) {
        ProcMeminfoSample(total, avail.coerceAtLeast(0), free.coerceAtLeast(0), "Medido")
      } else {
        null
      }
    } catch (_: Exception) {
      null
    }
  }

  fun readCpuTicks(): CpuTicksSample? {
    if (NativeBridge.isLoaded) {
      val arr = NativeBridge.nativeReadCpuTicks()
      if (arr.size == 2 && arr[1] > 0) {
        return CpuTicksSample(arr[0], arr[1], "Medido")
      }
    }
    return readCpuTicksKotlin(File("/proc/stat"))
  }

  internal fun readCpuTicksKotlin(file: File): CpuTicksSample? {
    if (!file.exists() || !file.canRead()) return null
    return try {
      val firstLine = file.bufferedReader().use { it.readLine() } ?: return null
      parseCpuStatLine(firstLine, "Medido")
    } catch (_: Exception) {
      null
    }
  }

  internal fun parseCpuStatLine(line: String, source: String): CpuTicksSample? {
    if (!line.startsWith("cpu ")) return null
    val parts = line.trim().split(Regex("\\s+"))
    if (parts.size < 5) return null
    val nums = parts.drop(1).mapNotNull { it.toLongOrNull() }
    if (nums.size < 4) return null
    val user = nums[0]
    val nice = nums[1]
    val sys = nums[2]
    val idle = nums[3]
    val iowait = nums.getOrElse(4) { 0L }
    val irq = nums.getOrElse(5) { 0L }
    val softirq = nums.getOrElse(6) { 0L }
    val steal = nums.getOrElse(7) { 0L }
    val busy = user + nice + sys + irq + softirq + steal
    val total = busy + idle + iowait
    return if (total > 0) CpuTicksSample(busy, total, source) else null
  }

  fun runDiagnostics(iterations: Int = 100_000): EngineDiagnosticResult {
    val n = iterations.coerceIn(1_000, 1_000_000)
    val kStart = System.nanoTime()
    var acc = -7046029254386353131L // 0x9E3779B97F4A7C15
    for (i in 0 until n) {
      acc = acc xor (i.toLong() * -4658895280553007687L)
      acc = (acc shl 13) or (acc ushr 51)
      acc *= -7723592293110705685L
    }
    val kNs = (System.nanoTime() - kStart).coerceAtLeast(1L)
    // Prevent dead-code elimination by referencing acc in a trivial check
    val guard = acc == 0L

    val nativeReady = NativeBridge.isLoaded
    val nativeRes = if (nativeReady) NativeBridge.nativeRunBenchmark(n) else LongArray(0)
    val nativeNs = if (nativeRes.size == 2 && nativeRes[0] > 0) nativeRes[0] else null
    val nativeFaster = nativeNs != null && nativeNs < kNs

    val memOk = readProcMeminfo() != null
    val cpuOk = readCpuTicks() != null

    val backend = when {
      nativeReady && nativeFaster -> "C++20 JNI (ganho medido sobre Kotlin)"
      nativeReady -> "Kotlin (JNI disponível, sem ganho relevante)"
      else -> "Kotlin (fallback automático — módulo nativo ausente)"
    }
    val reason = when {
      !nativeReady && guard -> "Biblioteca nativa libakuma_perf.so não carregada; usando fallback Kotlin"
      !nativeReady -> "Biblioteca nativa libakuma_perf.so não carregada; usando fallback Kotlin"
      !cpuOk -> "/proc/stat restrito pelo SELinux neste dispositivo"
      else -> null
    }
    return EngineDiagnosticResult(
      nativeAvailable = nativeReady,
      activeBackend = backend,
      kotlinDurationNs = kNs,
      nativeDurationNs = nativeNs,
      nativeFasterThanKotlin = nativeFaster,
      meminfoReadable = memOk,
      cpuStatReadable = cpuOk,
      reason = reason,
    )
  }

  private fun extractKb(line: String): Long {
    val digits = StringBuilder()
    for (ch in line) {
      if (ch in '0'..'9') digits.append(ch)
      else if (digits.isNotEmpty()) break
    }
    return digits.toString().toLongOrNull() ?: -1L
  }
}
