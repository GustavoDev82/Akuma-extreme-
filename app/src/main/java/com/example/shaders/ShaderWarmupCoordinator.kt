package com.example.shaders

import com.example.data.AkumaDao
import com.example.data.ShaderResultEntity
import com.example.engine.TweakEngine
import com.example.engine.TweakOutcome
import com.example.shizuku.ShellExecutor
import com.example.telemetry.TelemetryRepository
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ShaderState(
  val pkg: String = "",
  val step: Int = 0, // 0 idle, 1..5 steps, 6 done
  val statusText: String = "",
  val storageOk: Boolean? = null,
  val conditionsOk: Boolean? = null,
  val cacheBeforeKb: Long? = null,
  val cacheAfterKb: Long? = null,
  val p95BeforeMs: Double? = null,
  val p95AfterMs: Double? = null,
  val jankBefore: Int? = null,
  val jankAfter: Int? = null,
  val source: String = "Indisponível",
  val running: Boolean = false,
)

class ShaderWarmupCoordinator(
  private val shell: ShellExecutor,
  private val telemetry: TelemetryRepository,
  private val engine: TweakEngine,
  private val dao: AkumaDao,
) {
  private val _state = MutableStateFlow(ShaderState())
  val state: StateFlow<ShaderState> = _state.asStateFlow()

  private var startedAtMs: Long = 0L

  suspend fun startWarmup(pkg: String): ShaderState {
    if (_state.value.running) {
      return _state.value
    }
    if (pkg.isBlank()) {
      val err = ShaderState(pkg = pkg, step = 0, statusText = "Selecione um jogo antes de iniciar o aquecimento.")
      _state.value = err
      return err
    }
    startedAtMs = System.currentTimeMillis()
    _state.value = ShaderState(pkg = pkg, step = 1, statusText = "Etapa 1/5: Verificando armazenamento e baseline…", running = true)

    // Step 1: precheck storage (read-only)
    val snap1 = telemetry.captureSnapshot(includeFpsViaShizuku = false)
    val storageOk = snap1.storageFreeGb >= 3.0
    var cacheBeforeKb: Long? = null
    if (shell.isAvailable()) {
      val diskRes = shell.exec(listOf("dumpsys", "diskstats"))
      if (diskRes.isSuccess) {
        cacheBeforeKb = parsePackageCacheKb(diskRes.stdout, pkg)
      }
    }

    // Step 2: precheck battery & thermal
    val batteryOk = snap1.batteryPercent >= 30 || snap1.batteryCharging
    val thermalVal = snap1.thermalStatus.numeric?.toInt() ?: 0
    val thermalOk = thermalVal <= 1 // NONE or LIGHT
    val conditionsOk = batteryOk && thermalOk

    if (!storageOk || !conditionsOk) {
      val reason = buildString {
        if (!storageOk) append("Espaço livre abaixo de 3 GB (${String.format("%.1f", snap1.storageFreeGb)} GB). ")
        if (!batteryOk) append("Bateria abaixo de 30% (${snap1.batteryPercent}%). ")
        if (!thermalOk) append("Temperatura já elevada (${snap1.thermalStatus.value}).")
      }.trim()
      val paused = ShaderState(
        pkg = pkg,
        step = 2,
        statusText = "Adiado: $reason",
        storageOk = storageOk,
        conditionsOk = conditionsOk,
        cacheBeforeKb = cacheBeforeKb,
        source = "Sistema",
        running = false,
      )
      _state.value = paused
      return paused
    }

    // Measure baseline SurfaceFlinger frame stats if Shizuku available
    val baselineStats = measureLayerStats(pkg)

    // Step 3: ART speed-profile preparation (reuses cpu.art.compile)
    _state.value = ShaderState(
      pkg = pkg,
      step = 3,
      statusText = "Etapa 3/5: Preparando código ART (speed-profile)…",
      storageOk = true,
      conditionsOk = true,
      cacheBeforeKb = cacheBeforeKb,
      p95BeforeMs = baselineStats?.first,
      jankBefore = baselineStats?.second,
      source = if (shell.isAvailable()) "Medido" else "Sistema",
      running = true,
    )
    if (shell.isAvailable()) {
      engine.applyTweak("cpu.art.compile", pkg, mapOf("filter" to "speed-profile"))
    }

    // Step 4: Launch game and guide user
    _state.value = _state.value.copy(
      step = 4,
      statusText = "Etapa 4/5: Jogo iniciado! Jogue 1 partida ou ~10 min em áreas variadas mantendo carregando e frio. Ao concluir, toque em Medir.",
    )
    if (shell.isAvailable()) {
      val launchRes = engine.applyTweak("shaders.warmup.launch", pkg)
      if (launchRes.outcome == TweakOutcome.FAILED) {
        _state.value = _state.value.copy(statusText = "Etapa 4/5: Abra o jogo manualmente e jogue ~10 min; depois toque em Medir.")
      }
    }
    return _state.value
  }

  suspend fun finishAndMeasure(): ShaderState {
    val cur = _state.value
    if (cur.pkg.isBlank()) return cur
    _state.value = cur.copy(step = 5, statusText = "Etapa 5/5: Medindo estabilidade de quadros e cache…")

    var cacheAfterKb: Long? = null
    if (shell.isAvailable()) {
      val diskRes = shell.exec(listOf("dumpsys", "diskstats"))
      if (diskRes.isSuccess) {
        cacheAfterKb = parsePackageCacheKb(diskRes.stdout, cur.pkg)
      }
    }
    val afterStats = measureLayerStats(cur.pkg)
    val p95Before = cur.p95BeforeMs
    val p95After = afterStats?.first
    val jankBefore = cur.jankBefore
    val jankAfter = afterStats?.second

    val summary = when {
      p95Before != null && p95After != null ->
        "Aquecimento concluído; variação p95 foi de ${String.format("%.1f", p95Before)} ms para ${String.format("%.1f", p95After)} ms."
      afterStats != null ->
        "Aquecimento concluído; p95 medido em ${String.format("%.1f", afterStats.first)} ms."
      else ->
        "Aquecimento concluído; leitura de frame time indisponível neste dispositivo/camada."
    }

    dao.insertShaderResult(
      ShaderResultEntity(
        pkg = cur.pkg,
        startedAtMs = startedAtMs.takeIf { it > 0 } ?: System.currentTimeMillis(),
        completedAtMs = System.currentTimeMillis(),
        cacheBeforeKb = cur.cacheBeforeKb,
        cacheAfterKb = cacheAfterKb,
        p95BeforeMs = p95Before,
        p95AfterMs = p95After,
        jankBefore = jankBefore,
        jankAfter = jankAfter,
        summary = summary,
      )
    )

    val done = cur.copy(
      step = 6,
      statusText = summary,
      cacheAfterKb = cacheAfterKb,
      p95AfterMs = p95After,
      jankAfter = jankAfter,
      source = if (afterStats != null) "Medido" else "Indisponível",
      running = false,
    )
    _state.value = done
    return done
  }

  fun stop(): ShaderState {
    val stopped = ShaderState(pkg = _state.value.pkg, step = 0, statusText = "Fluxo encerrado.", running = false)
    _state.value = stopped
    return stopped
  }

  private suspend fun measureLayerStats(pkg: String): Pair<Double, Int>? {
    if (!shell.isAvailable()) return null
    val listRes = shell.exec(listOf("dumpsys", "SurfaceFlinger", "--list"))
    if (!listRes.isSuccess) return null
    val layer = listRes.stdout.lines().map { it.trim() }
      .lastOrNull { it.contains(pkg) } ?: return null
    val latRes = shell.exec(listOf("dumpsys", "SurfaceFlinger", "--latency", layer))
    if (!latRes.isSuccess) return null
    return parseP95AndJank(latRes.stdout)
  }

  companion object {
    fun parseP95AndJank(output: String): Pair<Double, Int>? {
      val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
      if (lines.size < 5) return null
      val refreshPeriodNs = lines[0].toLongOrNull()?.takeIf { it > 0 } ?: 16_666_666L
      val times = lines.drop(1).mapNotNull { line ->
        line.split(Regex("\\s+")).getOrNull(1)?.toLongOrNull()?.takeIf { it > 0 && it < Long.MAX_VALUE / 2 }
      }
      if (times.size < 4) return null
      val deltasMs = times.zipWithNext { a, b -> (b - a) / 1_000_000.0 }.filter { it in 1.0..500.0 }.sorted()
      if (deltasMs.isEmpty()) return null
      val idx = ((deltasMs.size - 1) * 0.95).roundToInt().coerceIn(0, deltasMs.lastIndex)
      val p95 = deltasMs[idx]
      val frameBudgetMs = (refreshPeriodNs / 1_000_000.0) * 1.5
      val jankCount = deltasMs.count { it > frameBudgetMs }
      return p95 to jankCount
    }

    fun parsePackageCacheKb(diskstats: String, pkg: String): Long? {
      val line = diskstats.lines().firstOrNull { it.contains(pkg) } ?: return null
      val nums = Regex("\\d+").findAll(line).mapNotNull { it.value.toLongOrNull() }.toList()
      return nums.lastOrNull()
    }
  }
}
