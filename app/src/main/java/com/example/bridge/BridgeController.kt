package com.example.bridge

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.BuildConfig
import com.example.catalog.CatalogBundle
import com.example.catalog.TweakCategory
import com.example.data.AkumaDao
import com.example.data.BenchmarkEntity
import com.example.data.GameSessionEntity
import com.example.data.PreferencesRepository
import com.example.engine.TweakEngine
import com.example.performance.AkumaPerformanceEngine
import com.example.session.GameSessionService
import com.example.shaders.ShaderWarmupCoordinator
import com.example.shizuku.ShizukuManager
import com.example.telemetry.GameDetector
import com.example.telemetry.TelemetryRepository
import com.example.telemetry.TelemetrySnapshot
import com.example.util.AkumaLogger
import com.example.util.CrashHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

class BridgeController(
  private val context: Context,
  private val catalog: CatalogBundle,
  private val preferences: PreferencesRepository,
  private val shizuku: ShizukuManager,
  private val telemetry: TelemetryRepository,
  private val gameDetector: GameDetector,
  private val tweakEngine: TweakEngine,
  private val shaderCoordinator: ShaderWarmupCoordinator,
  private val dao: AkumaDao,
  private val logger: AkumaLogger,
  private val crashHandler: CrashHandler,
  private val scope: CoroutineScope,
  private val onRequestPostNotifications: () -> Unit,
) {

  @Volatile private var activeSessionId: Long? = null
  @Volatile private var activeSessionPkg: String? = null
  @Volatile private var activeSessionBaseline: TelemetrySnapshot? = null
  private val sessionMutex = Mutex()
  @Volatile var currentScreen: String = "splash"
    private set

  private var emitEvent: ((String, JSONObject) -> Unit)? = null

  fun attachEmitter(emitter: (String, JSONObject) -> Unit) {
    emitEvent = emitter
  }

  fun pushEvent(event: String, data: JSONObject) {
    emitEvent?.invoke(event, data)
  }

  fun handleMessage(rawJson: String, reply: (String) -> Unit) {
    val req = try {
      JSONObject(rawJson)
    } catch (_: Exception) {
      reply(errorEnvelope("", "BAD_JSON", "Mensagem JSON malformada"))
      return
    }
    val id = req.optString("id", "")
    val version = req.optInt("v", 0)
    val type = req.optString("type", "")
    val payload = req.optJSONObject("payload") ?: JSONObject()

    if (version != 1) {
      reply(errorEnvelope(id, "BAD_VERSION", "Versão de bridge não suportada: $version"))
      return
    }
    if (type !in ALLOWED_TYPES) {
      logger.warn("Bridge", "Tipo não autorizado bloqueado: $type")
      reply(errorEnvelope(id, "FORBIDDEN_TYPE", "Tipo de mensagem não permitido: $type"))
      return
    }

    scope.launch(Dispatchers.IO) {
      val response = runCatching { dispatch(id, type, payload) }
        .getOrElse { err ->
          logger.error("Bridge", "Erro em $type", err)
          errorEnvelope(id, "INTERNAL_ERROR", err.message ?: "Erro interno")
        }
      reply(response)
    }
  }

  private suspend fun dispatch(id: String, type: String, payload: JSONObject): String {
    return when (type) {
      "app.getState" -> {
        val prefs = preferences.getCurrent()
        val shiz = shizuku.refreshStatus()
        okEnvelope(
          id,
          JSONObject()
            .put("language", prefs.language)
            .put("mode", prefs.mode)
            .put("adpfHintsEnabled", prefs.adpfHintsEnabled)
            .put("activeGamePkg", prefs.activeGamePkg)
            .put("activeProfileId", prefs.activeProfileId)
            .put("shizukuStatus", shiz.status.wireValue)
            .put("shizukuBound", shiz.serviceBound)
            .put("androidVersion", Build.VERSION.RELEASE)
            .put("sdkInt", Build.VERSION.SDK_INT)
            .put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL)
            .put("appVersion", BuildConfig.VERSION_NAME)
            .put("catalogSha256", catalog.sha256)
            .put("catalogVerified", catalog.verified)
            .put("usageStatsGranted", gameDetector.hasUsageStatsPermission())
            .put("sessionActive", activeSessionId != null)
            .put("sessionPkg", activeSessionPkg ?: ""),
          source = "Sistema",
        )
      }

      "app.setSettings" -> {
        if (payload.has("language")) preferences.setLanguage(payload.getString("language"))
        if (payload.has("mode")) preferences.setMode(payload.getString("mode"))
        if (payload.has("adpfHintsEnabled")) preferences.setAdpfHints(payload.getBoolean("adpfHintsEnabled"))
        okEnvelope(id, JSONObject().put("saved", true), "Sistema")
      }

      "metrics.setScreen" -> {
        currentScreen = payload.optString("screen", "home")
        okEnvelope(id, JSONObject().put("screen", currentScreen), "Sistema")
      }

      "device.getInfo" -> {
        val modes = telemetry.getSupportedDisplayModes()
        val modesArr = JSONArray()
        modes.forEach { m ->
          modesArr.put(JSONObject().put("w", m.width).put("h", m.height).put("hz", m.refreshHz))
        }
        val maxHz = modes.maxOfOrNull { it.refreshHz } ?: 60
        okEnvelope(
          id,
          JSONObject()
            .put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL)
            .put("androidRelease", Build.VERSION.RELEASE)
            .put("sdkInt", Build.VERSION.SDK_INT)
            .put("adpfSupported", telemetry.isAdpfSupported())
            .put("maxRefreshHz", maxHz)
            .put("displayModes", modesArr),
          source = "Sistema",
        )
      }

      "metrics.snapshot" -> {
        val prefs = preferences.getCurrent()
        val snap = telemetry.captureSnapshot(
          includeFpsViaShizuku = currentScreen == "monitor" || activeSessionId != null,
          activePkg = activeSessionPkg ?: prefs.activeGamePkg,
        )
        okEnvelope(id, snapshotToJson(snap), snap.ramSource)
      }

      "memory.optimize" -> {
        val before = telemetry.captureSnapshot(includeFpsViaShizuku = false)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        var killed = 0
        val apps = gameDetector.listLaunchableAppsFallback()
        for (app in apps) {
          if (app.pkg != activeSessionPkg) {
            runCatching {
              am.killBackgroundProcesses(app.pkg)
              killed++
            }
          }
        }
        val after = telemetry.captureSnapshot(includeFpsViaShizuku = false)
        okEnvelope(
          id,
          JSONObject()
            .put("beforeUsedMb", before.ramUsedMb)
            .put("afterUsedMb", after.ramUsedMb)
            .put("totalMb", after.ramTotalMb)
            .put("deltaMb", before.ramUsedMb - after.ramUsedMb)
            .put("processesSignaled", killed)
            .put("honestNote", "Encerra processos em cache permitidos pelo Android; o sistema pode reabri-los sob demanda."),
          source = after.ramSource,
        )
      }

      "games.list" -> {
        val games = gameDetector.listInstalledGames()
        val list = if (games.isNotEmpty()) games else gameDetector.listLaunchableAppsFallback()
        val prefs = preferences.getCurrent()
        val arr = JSONArray()
        list.forEach { g ->
          arr.put(
            JSONObject()
              .put("pkg", g.pkg)
              .put("label", g.label)
              .put("categoryDetected", g.categoryDetected)
          )
        }
        okEnvelope(
          id,
          JSONObject()
            .put("games", arr)
            .put("activePkg", prefs.activeGamePkg)
            .put("detectedAsGames", games.isNotEmpty()),
          source = "Sistema",
        )
      }

      "games.setActive" -> {
        val pkg = payload.optString("pkg", "").trim()
        preferences.setActiveGame(pkg)
        okEnvelope(id, JSONObject().put("activePkg", pkg), "Sistema")
      }

      "catalog.list" -> {
        val categoryFilter = payload.optString("category", "")
        val pkg = payload.optString("pkg", preferences.getCurrent().activeGamePkg)
        val prefs = preferences.getCurrent()
        val snapshots = dao.getAllSnapshots().associateBy { it.tweakId }
        val filtered = catalog.tweaks.filter { t ->
          (categoryFilter.isBlank() || t.category.id == categoryFilter) &&
            (!t.experimental || prefs.mode == "experimental")
        }
        val modes = telemetry.getSupportedDisplayModes()
        val maxHz = modes.maxOfOrNull { it.refreshHz } ?: 60
        val catsArr = JSONArray()
        for (cat in catalog.categories) {
          catsArr.put(
            JSONObject()
              .put("id", cat.id)
              .put("icon", cat.icon)
              .put("label", if (prefs.language == "en") cat.titleEn else cat.titlePt)
              .put("note", if (prefs.language == "en") cat.noteEn else cat.notePt)
          )
        }
        val arr = JSONArray()
        for (t in filtered) {
          val probe = tweakEngine.probeTweak(t, pkg.ifBlank { null })
          val snap = snapshots[t.id]
          val state = when {
            !probe.supported && t.privilege == "shizuku" && !shizuku.isAvailable() -> "needs_shizuku"
            !probe.supported -> "unsupported"
            snap != null -> "applied"
            else -> "idle"
          }
          val paramsObj = JSONObject()
          for ((pName, pSpec) in t.params) {
            if (pSpec.type == "game" || pSpec.type == "derived") continue
            val pJson = JSONObject()
              .put("type", pSpec.type)
              .put("default", pSpec.defaultValue ?: "")
            when (pSpec.from) {
              "display.supportedRefreshRates" -> {
                val hzVals = modes.map { it.refreshHz.toString() }.distinct().ifEmpty { listOf("60") }
                pJson.put("values", JSONArray(hzVals)).put("default", maxHz.toString())
              }
              "game.supportedFps" -> {
                val fpsVals = pSpec.fallback.ifEmpty { listOf("30", "45", "60", "90", "120") }
                pJson.put("values", JSONArray(fpsVals)).put("default", pSpec.defaultValue ?: "60")
              }
              else -> {
                if (pSpec.values.isNotEmpty()) pJson.put("values", JSONArray(pSpec.values))
              }
            }
            if (pSpec.min != null) pJson.put("min", pSpec.min)
            if (pSpec.max != null) pJson.put("max", pSpec.max)
            if (pSpec.step != null) pJson.put("step", pSpec.step)
            paramsObj.put(pName, pJson)
          }
          val title = if (prefs.language == "en") t.titleEn else t.titlePt
          val summary = if (prefs.language == "en") t.summaryEn else t.summaryPt
          val detailNote = if (prefs.language == "en") t.detailNoteEn else t.detailNotePt
          val confirmMsg = if (prefs.language == "en") t.confirm?.messageEn.orEmpty() else t.confirm?.messagePt.orEmpty()
          val argvStr = t.apply.joinToString("\n") { it.argv.joinToString(" ") }
          val revStr = when (t.revert.mode) {
            "none" -> "Sem reversão necessária (${t.type})"
            "commands" -> t.revert.commands.joinToString("\n") { it.joinToString(" ") }
            else -> "Restaura valor salvo anteriormente"
          }
          arr.put(
            JSONObject()
              .put("id", t.id)
              .put("category", t.category.id)
              .put("type", t.type)
              .put("title", title)
              .put("summary", summary)
              .put("detailNote", detailNote)
              .put("confirmMessage", confirmMsg)
              .put("scope", t.scope)
              .put("privilege", t.privilege)
              .put("risk", t.risk)
              .put("confidence", t.confidence)
              .put("validated", t.validated)
              .put("experimental", t.experimental)
              .put("diagnostic", t.diagnostic)
              .put("restartApp", t.restartApp)
              .put("requiresDisplayConfirm", t.requiresDisplayConfirm)
              .put("supported", probe.supported)
              .put("unsupportedReason", probe.reason ?: "")
              .put("state", state)
              .put("currentValue", snap?.previousValue ?: "")
              .put("icon", t.icon)
              .put("params", paramsObj)
              .put("argv", argvStr)
              .put("revertInfo", revStr)
          )
        }
        okEnvelope(id, JSONObject().put("tweaks", arr).put("categories", catsArr), "Sistema")
      }

      "profile.list" -> {
        val prefs = preferences.getCurrent()
        val arr = JSONArray()
        for (p in catalog.profiles) {
          val title = if (prefs.language == "en") p.titleEn else p.titlePt
          arr.put(
            JSONObject()
              .put("id", p.id)
              .put("title", title)
              .put("count", p.items.size)
          )
        }
        okEnvelope(id, JSONObject().put("profiles", arr).put("activeProfileId", prefs.activeProfileId), "Sistema")
      }

      "profile.apply" -> {
        val rawProfileId = payload.optString("profileId", "equilibrado")
        val profileId = PreferencesRepository.normalizeProfileId(rawProfileId)
        val pkg = payload.optString("pkg", preferences.getCurrent().activeGamePkg)
        preferences.setActiveProfile(profileId)
        val results = tweakEngine.applyProfile(profileId, pkg)
        val arr = JSONArray()
        results.forEach { r ->
          arr.put(
            JSONObject()
              .put("tweakId", r.tweakId)
              .put("outcome", r.outcome.wireValue)
              .put("before", r.beforeValue)
              .put("after", r.afterValue)
              .put("message", r.message)
          )
        }
        okEnvelope(id, JSONObject().put("profileId", profileId).put("results", arr), "Medido")
      }

      "profile.revert" -> {
        val results = tweakEngine.revertAll(sessionOnly = false)
        okEnvelope(id, JSONObject().put("revertedCount", results.size), "Sistema")
      }

      "tweak.apply" -> {
        val tweakId = payload.getString("id")
        val pkg = payload.optString("pkg", preferences.getCurrent().activeGamePkg).ifBlank { null }
        val params = jsonObjToMap(payload.optJSONObject("params"))
        val res = tweakEngine.applyTweak(tweakId, pkg, params)
        okEnvelope(
          id,
          JSONObject()
            .put("tweakId", res.tweakId)
            .put("outcome", res.outcome.wireValue)
            .put("before", res.beforeValue)
            .put("after", res.afterValue)
            .put("message", res.message)
            .put("pendingDisplayConfirm", res.pendingDisplayConfirm),
          source = "Medido",
        )
      }

      "tweak.revert" -> {
        val tweakId = payload.getString("id")
        val pkg = payload.optString("pkg", preferences.getCurrent().activeGamePkg).ifBlank { null }
        val res = tweakEngine.revertTweak(tweakId, pkg)
        okEnvelope(
          id,
          JSONObject()
            .put("tweakId", res.tweakId)
            .put("outcome", res.outcome.wireValue)
            .put("before", res.beforeValue)
            .put("after", res.afterValue)
            .put("message", res.message),
          source = "Medido",
        )
      }

      "tweak.confirmDisplay" -> {
        val tweakId = payload.getString("id")
        val pkg = payload.optString("pkg", preferences.getCurrent().activeGamePkg).ifBlank { null }
        tweakEngine.confirmDisplayTweak(tweakId, pkg)
        okEnvelope(id, JSONObject().put("confirmed", true), "Sistema")
      }

      "session.start" -> {
        sessionMutex.withLock {
          val pkg = payload.optString("pkg", preferences.getCurrent().activeGamePkg)
          val prefs = preferences.getCurrent()
          if (pkg.isBlank()) {
            return errorEnvelope(id, "NO_GAME", "Selecione um jogo antes de iniciar a sessão")
          }
          onRequestPostNotifications()
          val baseline = telemetry.captureSnapshot(includeFpsViaShizuku = true, activePkg = pkg)
          activeSessionBaseline = baseline
          activeSessionPkg = pkg
          preferences.setWatchdogSessionPkg(pkg)
          val sessionId = dao.insertSession(
            GameSessionEntity(
              pkg = pkg,
              profileId = prefs.activeProfileId,
              startedAtMs = System.currentTimeMillis(),
              endedAtMs = null,
              baselineRamFreeMb = baseline.ramTotalMb - baseline.ramUsedMb,
              baselineTempC = baseline.temperatureC.numeric,
              baselineFps = baseline.fps.numeric,
              endRamFreeMb = null,
              endTempC = null,
              endFps = null,
              verdict = null,
            )
          )
          activeSessionId = sessionId
          GameSessionService.onSessionStopRequested = {
            scope.launch(Dispatchers.IO) { stopActiveSessionInternal() }
          }
          GameSessionService.start(context, pkg)
          val applied = if (shizuku.isAvailable() && prefs.activeProfileId != "personalizado") {
            tweakEngine.applyProfile(prefs.activeProfileId, pkg, sessionScoped = true).size
          } else 0
          pushEvent("session.state", JSONObject().put("active", true).put("pkg", pkg))
          okEnvelope(
            id,
            JSONObject()
              .put("sessionId", sessionId)
              .put("pkg", pkg)
              .put("appliedCount", applied)
              .put("baselineRamFreeMb", baseline.ramTotalMb - baseline.ramUsedMb)
              .put("baselineFps", baseline.fps.value),
            source = baseline.fps.source,
          )
        }
      }

      "session.stop" -> {
        val summary = stopActiveSessionInternal()
        okEnvelope(id, summary, source = "Medido")
      }

      "shaders.start" -> {
        val pkg = payload.optString("pkg", preferences.getCurrent().activeGamePkg)
        val state = shaderCoordinator.startWarmup(pkg)
        okEnvelope(id, shaderStateToJson(state), state.source)
      }

      "shaders.measure" -> {
        val state = shaderCoordinator.finishAndMeasure()
        okEnvelope(id, shaderStateToJson(state), state.source)
      }

      "shaders.status" -> {
        val state = shaderCoordinator.state.value
        val pkg = payload.optString("pkg", preferences.getCurrent().activeGamePkg)
        val history = if (pkg.isNotBlank()) dao.getShaderResults(pkg) else emptyList()
        val histArr = JSONArray()
        history.forEach { h ->
          histArr.put(
            JSONObject()
              .put("summary", h.summary)
              .put("completedAtMs", h.completedAtMs)
          )
        }
        okEnvelope(id, shaderStateToJson(state).put("history", histArr), state.source)
      }

      "shaders.stop" -> {
        val state = shaderCoordinator.stop()
        okEnvelope(id, shaderStateToJson(state), "Sistema")
      }

      "shizuku.status" -> {
        val snap = shizuku.refreshStatus()
        okEnvelope(
          id,
          JSONObject()
            .put("status", snap.status.wireValue)
            .put("bound", snap.serviceBound)
            .put("shellUid", snap.shellUid ?: -1),
          source = "Sistema",
        )
      }

      "shizuku.requestPermission" -> {
        shizuku.requestPermission()
        val snap = shizuku.refreshStatus()
        okEnvelope(id, JSONObject().put("status", snap.status.wireValue), "Sistema")
      }

      "permissions.requestUsageStats" -> {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
        okEnvelope(id, JSONObject().put("opened", true), "Sistema")
      }

      "report.compat" -> {
        val probes = tweakEngine.buildCompatibilityReport()
        val arr = JSONArray()
        probes.forEach { p ->
          arr.put(
            JSONObject()
              .put("id", p.tweakId)
              .put("supported", p.supported)
              .put("reason", p.reason ?: "")
          )
        }
        okEnvelope(
          id,
          JSONObject()
            .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            .put("sdkInt", Build.VERSION.SDK_INT)
            .put("androidRelease", Build.VERSION.RELEASE)
            .put("total", probes.size)
            .put("supportedCount", probes.count { it.supported })
            .put("items", arr),
          source = "Sistema",
        )
      }

      "audit.list" -> {
        val items = dao.getRecentAudit(80)
        val arr = JSONArray()
        items.forEach { a ->
          arr.put(
            JSONObject()
              .put("tweakId", a.tweakId)
              .put("pkg", a.pkg ?: "")
              .put("action", a.action)
              .put("before", a.beforeValue)
              .put("after", a.afterValue)
              .put("outcome", a.outcome)
              .put("detail", a.detail)
              .put("timestampMs", a.timestampMs)
          )
        }
        okEnvelope(id, JSONObject().put("entries", arr), "Sistema")
      }

      "diagnostics.run" -> {
        val res = AkumaPerformanceEngine.runDiagnostics()
        dao.insertBenchmark(
          BenchmarkEntity(
            backend = res.activeBackend,
            kotlinDurationNs = res.kotlinDurationNs,
            nativeDurationNs = res.nativeDurationNs,
            timestampMs = System.currentTimeMillis(),
          )
        )
        okEnvelope(
          id,
          JSONObject()
            .put("nativeAvailable", res.nativeAvailable)
            .put("activeBackend", res.activeBackend)
            .put("kotlinDurationNs", res.kotlinDurationNs)
            .put("nativeDurationNs", res.nativeDurationNs ?: -1L)
            .put("nativeFasterThanKotlin", res.nativeFasterThanKotlin)
            .put("meminfoReadable", res.meminfoReadable)
            .put("cpuStatReadable", res.cpuStatReadable)
            .put("reason", res.reason ?: ""),
          source = "Medido",
        )
      }

      "crash.getLast" -> {
        okEnvelope(id, JSONObject().put("report", crashHandler.readLastCrashReport() ?: ""), "Sistema")
      }

      "licenses.list" -> {
        val arr = JSONArray()
          .put(JSONObject().put("name", "AndroidX Jetpack (Core, WebKit, Room, DataStore, Lifecycle, Compose)").put("license", "Apache-2.0"))
          .put(JSONObject().put("name", "Shizuku API & Provider (RikkaApps)").put("license", "Apache-2.0"))
          .put(JSONObject().put("name", "Kotlin Standard Library & Coroutines").put("license", "Apache-2.0"))
        okEnvelope(id, JSONObject().put("licenses", arr), "Sistema")
      }

      else -> errorEnvelope(id, "UNHANDLED", "Tipo não tratado")
    }
  }

  private suspend fun stopActiveSessionInternal(): JSONObject = sessionMutex.withLock {
      val sid = activeSessionId
      val pkg = activeSessionPkg
      val base = activeSessionBaseline
      activeSessionId = null
      activeSessionPkg = null
      activeSessionBaseline = null
      GameSessionService.stop(context)
      tweakEngine.revertAll(sessionOnly = true)
      preferences.setWatchdogSessionPkg("")

      val end = telemetry.captureSnapshot(includeFpsViaShizuku = true, activePkg = pkg)
      val endFreeMb = end.ramTotalMb - end.ramUsedMb
      val verdict = if (base != null && base.fps.numeric != null && end.fps.numeric != null) {
        val diff = end.fps.numeric - base.fps.numeric
        if (diff >= 1.5) {
          "FPS médio subiu de ${base.fps.numeric.toInt()} para ${end.fps.numeric.toInt()}."
        } else {
          "Sem melhora mensurável de FPS (${base.fps.numeric.toInt()} -> ${end.fps.numeric.toInt()})."
        }
      } else {
        "Sessão encerrada e ajustes de sessão revertidos; FPS antes/depois indisponível sem Shizuku ativo."
      }
      if (sid != null) {
        dao.finishSession(sid, System.currentTimeMillis(), endFreeMb, end.temperatureC.numeric, end.fps.numeric, verdict)
      }
      pushEvent("session.state", JSONObject().put("active", false).put("verdict", verdict))
      return JSONObject()
        .put("verdict", verdict)
        .put("beforeFps", base?.fps?.value ?: "Indisponível")
        .put("afterFps", end.fps.value)
        .put("beforeRamFreeMb", base?.let { it.ramTotalMb - it.ramUsedMb } ?: 0L)
    return@withLock JSONObject()
      .put("verdict", verdict)
      .put("beforeFps", base?.fps?.value ?: "Indisponível")
      .put("afterFps", end.fps.value)
      .put("beforeRamFreeMb", base?.let { it.ramTotalMb - it.ramUsedMb } ?: 0L)
      .put("afterRamFreeMb", endFreeMb)
  }

  private fun snapshotToJson(s: TelemetrySnapshot): JSONObject {
    return JSONObject()
      .put("ramUsedMb", s.ramUsedMb)
      .put("ramTotalMb", s.ramTotalMb)
      .put("ramPercent", s.ramPercent)
      .put("ramSource", s.ramSource)
      .put("cpu", metricJson(s.cpuPercent.value, s.cpuPercent.numeric, s.cpuPercent.source, s.cpuPercent.reason))
      .put("temp", metricJson(s.temperatureC.value, s.temperatureC.numeric, s.temperatureC.source, s.temperatureC.reason))
      .put("thermal", metricJson(s.thermalStatus.value, s.thermalStatus.numeric, s.thermalStatus.source, s.thermalStatus.reason))
      .put("fps", metricJson(s.fps.value, s.fps.numeric, s.fps.source, s.fps.reason))
      .put("batteryPercent", s.batteryPercent)
      .put("batteryCharging", s.batteryCharging)
      .put("batteryRemaining", metricJson(s.batteryRemaining.value, s.batteryRemaining.numeric, s.batteryRemaining.source, s.batteryRemaining.reason))
      .put("storageFreeGb", String.format("%.1f", s.storageFreeGb))
      .put("appRamMb", String.format("%.1f", s.appRamMb))
      .put("appCpuMs", s.appCpuMs)
      .put("adpfSupported", s.adpfSupported)
      .put("timestampMs", s.timestampMs)
  }

  private fun metricJson(v: String, num: Double?, src: String, reason: String?): JSONObject {
    return JSONObject()
      .put("value", v)
      .put("numeric", num ?: JSONObject.NULL)
      .put("source", src)
      .put("reason", reason ?: "")
  }

  private fun shaderStateToJson(s: com.example.shaders.ShaderState): JSONObject {
    return JSONObject()
      .put("pkg", s.pkg)
      .put("step", s.step)
      .put("statusText", s.statusText)
      .put("storageOk", s.storageOk ?: JSONObject.NULL)
      .put("conditionsOk", s.conditionsOk ?: JSONObject.NULL)
      .put("cacheBeforeKb", s.cacheBeforeKb ?: JSONObject.NULL)
      .put("cacheAfterKb", s.cacheAfterKb ?: JSONObject.NULL)
      .put("p95BeforeMs", s.p95BeforeMs ?: JSONObject.NULL)
      .put("p95AfterMs", s.p95AfterMs ?: JSONObject.NULL)
      .put("jankBefore", s.jankBefore ?: JSONObject.NULL)
      .put("jankAfter", s.jankAfter ?: JSONObject.NULL)
      .put("source", s.source)
      .put("running", s.running)
  }

  private fun jsonObjToMap(obj: JSONObject?): Map<String, String> {
    if (obj == null) return emptyMap()
    val map = mutableMapOf<String, String>()
    val keys = obj.keys()
    while (keys.hasNext()) {
      val k = keys.next()
      map[k] = obj.optString(k, "")
    }
    return map
  }

  private fun okEnvelope(id: String, data: JSONObject, source: String): String {
    return JSONObject()
      .put("v", 1)
      .put("id", id)
      .put("ok", true)
      .put("data", data)
      .put("source", source)
      .toString()
  }

  private fun errorEnvelope(id: String, code: String, message: String): String {
    return JSONObject()
      .put("v", 1)
      .put("id", id)
      .put("ok", false)
      .put("error", JSONObject().put("code", code).put("message", message))
      .toString()
  }

  companion object {
    val ALLOWED_TYPES = setOf(
      "app.getState",
      "app.setSettings",
      "device.getInfo",
      "metrics.snapshot",
      "metrics.setScreen",
      "memory.optimize",
      "games.list",
      "games.setActive",
      "catalog.list",
      "profile.list",
      "profile.apply",
      "profile.revert",
      "tweak.apply",
      "tweak.revert",
      "tweak.confirmDisplay",
      "session.start",
      "session.stop",
      "shaders.start",
      "shaders.measure",
      "shaders.status",
      "shaders.stop",
      "shizuku.status",
      "shizuku.requestPermission",
      "permissions.requestUsageStats",
      "report.compat",
      "audit.list",
      "diagnostics.run",
      "crash.getLast",
      "licenses.list",
    )
  }
}
