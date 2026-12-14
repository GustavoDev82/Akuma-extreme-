package com.example.engine

import android.os.Build
import com.example.catalog.ApplyCommand
import com.example.catalog.CatalogBundle
import com.example.catalog.StateDescriptor
import com.example.catalog.TweakDefinition
import com.example.data.AkumaDao
import com.example.data.AuditTrailEntity
import com.example.data.TweakSnapshotEntity
import com.example.shizuku.CommandDenylist
import com.example.shizuku.ShellExecutor
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

data class TweakApplyResult(
  val tweakId: String,
  val outcome: TweakOutcome,
  val beforeValue: String,
  val afterValue: String,
  val message: String,
  val pendingDisplayConfirm: Boolean = false,
)

data class ProbeResult(
  val tweakId: String,
  val supported: Boolean,
  val reason: String? = null,
)

class TweakEngine(
  private val catalog: CatalogBundle,
  private val shell: ShellExecutor,
  private val validator: ParameterValidator,
  private val dao: AkumaDao,
  private val scope: CoroutineScope,
  private val sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT },
  private val oemProvider: () -> String = { Build.MANUFACTURER.lowercase() },
) {

  private val pendingDisplayTimers = ConcurrentHashMap<String, Job>()

  fun findTweak(id: String): TweakDefinition? = catalog.tweaks.firstOrNull { it.id == id }

  private fun resolveTarget(tweak: TweakDefinition, rawParams: Map<String, String>): Pair<TweakDefinition, Map<String, String>> {
    if (tweak.type == "ref" && !tweak.ref.isNullOrBlank()) {
      val refDef = findTweak(tweak.ref)
      if (refDef != null) {
        return refDef to (tweak.refParams + rawParams)
      }
    }
    return tweak to rawParams
  }

  suspend fun probeTweak(tweak: TweakDefinition, pkg: String? = null): ProbeResult {
    val (target, _) = resolveTarget(tweak, emptyMap())
    val sdk = sdkIntProvider()
    if (sdk < target.minSdk) {
      return ProbeResult(tweak.id, false, "Requer Android SDK ${target.minSdk} (atual: $sdk)")
    }
    val oem = oemProvider()
    if ("any" !in target.oem && target.oem.none { oem.contains(it.lowercase()) }) {
      return ProbeResult(
        tweak.id,
        false,
        "Exclusivo para fabricante: ${target.oem.joinToString(", ")}",
      )
    }
    if (target.privilege == "shizuku" && !shell.isAvailable()) {
      return ProbeResult(tweak.id, false, "Requer Shizuku ativo e autorizado")
    }
    if (target.probe.isNotEmpty()) {
      val resolved = runCatching {
        validator.validateAndResolve(target, pkg, emptyMap())
      }.getOrElse { emptyMap() }
      for (probeStep in target.probe) {
        val argv = runCatching { validator.substituteArgv(probeStep.argv, resolved) }
          .getOrElse { return ProbeResult(tweak.id, false, it.message) }
        val res = shell.exec(argv)
        val okExpect = if (probeStep.expect != null) {
          ReadBackParser.verifyExpect(res.stdout, probeStep.expect, resolved)
        } else {
          !res.stdout.trim().equals("false", ignoreCase = true)
        }
        if (!res.isSuccess || !okExpect) {
          return ProbeResult(
            tweak.id,
            false,
            "Probe negativo no dispositivo: ${res.stderr.ifBlank { res.stdout.trim() }}",
          )
        }
      }
    }
    return ProbeResult(tweak.id, true, null)
  }

  suspend fun applyTweak(
    tweakId: String,
    pkg: String?,
    rawParams: Map<String, String> = emptyMap(),
    sessionScoped: Boolean = false,
  ): TweakApplyResult {
    val origTweak = findTweak(tweakId)
      ?: return TweakApplyResult(tweakId, TweakOutcome.FAILED, "", "", "Ajuste não encontrado no catálogo")
    val (tweak, effectiveParams) = resolveTarget(origTweak, rawParams)

    val probe = probeTweak(tweak, pkg)
    if (!probe.supported) {
      recordAudit(tweakId, pkg, "apply", "", "", TweakOutcome.UNSUPPORTED.wireValue, probe.reason.orEmpty())
      return TweakApplyResult(
        tweakId = tweakId,
        outcome = TweakOutcome.UNSUPPORTED,
        beforeValue = "",
        afterValue = "",
        message = probe.reason ?: "Não suportado neste aparelho",
      )
    }

    val resolved = try {
      validator.validateAndResolve(tweak, pkg, effectiveParams)
    } catch (e: Exception) {
      return TweakApplyResult(tweakId, TweakOutcome.FAILED, "", "", e.message ?: "Parâmetro inválido")
    }

    // Read current state snapshot
    val stateValues = captureStateValues(tweak, resolved)
    val beforeSummary = stateValues.values.filter { it.isNotBlank() }.joinToString(", ")
      .ifBlank { readCurrentValue(tweak, resolved) }

    // Guard onExisting: refuse_and_warn (e.g. engine.angle.per_app)
    if (tweak.onExisting == "refuse_and_warn") {
      val existingPkgs = stateValues.entries
        .firstOrNull { it.key.contains("angle_gl_driver_selection_pkgs") }
        ?.value
        .orEmpty()
      val targetPkg = resolved["pkg"].orEmpty()
      if (existingPkgs.isNotBlank() && existingPkgs != targetPkg) {
        val msg = "Configuração ANGLE existente para '$existingPkgs'; recusado para não sobrescrever."
        recordAudit(tweakId, targetPkg, "apply", existingPkgs, "", TweakOutcome.FAILED.wireValue, msg)
        return TweakApplyResult(tweakId, TweakOutcome.FAILED, existingPkgs, existingPkgs, msg)
      }
    }

    val snapshotKey = snapshotKey(tweakId, resolved["pkg"])
    val effectiveScoped = sessionScoped || tweak.sessionOnly
    if (dao.getSnapshot(snapshotKey) == null) {
      val serializedState = if (stateValues.isNotEmpty()) JSONObject(stateValues).toString() else beforeSummary
      dao.upsertSnapshot(
        TweakSnapshotEntity(
          key = snapshotKey,
          tweakId = tweakId,
          pkg = resolved["pkg"],
          previousValue = serializedState,
          paramsJson = JSONObject(resolved).toString(),
          appliedAtMs = System.currentTimeMillis(),
          sessionScoped = effectiveScoped,
        )
      )
    }

    // Substitute and execute apply commands (handle valueMode = append_csv + optional flags)
    val cmdList = buildApplyCommands(tweak, resolved, stateValues)
    var requiredTotal = 0
    var requiredSucceeded = 0
    var optionalSucceeded = false
    val errors = mutableListOf<String>()

    for (cmd in cmdList) {
      val deny = CommandDenylist.validate(cmd.argv)
      if (!deny.allowed) {
        return TweakApplyResult(tweakId, TweakOutcome.FAILED, beforeSummary, "", deny.reason ?: "Bloqueado")
      }
      if (!cmd.optional) requiredTotal++
      val res = shell.exec(cmd.argv, timeoutMs = tweak.timeoutMs)
      if (res.isSuccess) {
        if (cmd.optional) optionalSucceeded = true else requiredSucceeded++
      } else if (!cmd.optional) {
        errors.add(res.stderr.ifBlank { "exit=${res.exitCode}" })
      }
    }

    // Mandatory read-back verification
    val readSpec = tweak.read
    val result = if (readSpec != null) {
      val readArgv = validator.substituteArgv(readSpec.argv, resolved)
      val readRes = shell.exec(readArgv, timeoutMs = 5000L)
      val check = ReadBackParser.verify(
        spec = readSpec,
        stdout = readRes.stdout,
        resolvedParams = resolved,
        applyCommandsSucceeded = requiredSucceeded,
        applyCommandsTotal = requiredTotal,
      )
      val msg = when (check.outcome) {
        TweakOutcome.APPLIED -> "Aplicado e confirmado via read-back (${check.observedValue})"
        TweakOutcome.PARTIAL -> "Aplicado parcialmente (${errors.joinToString("; ")})"
        TweakOutcome.REVERTED_BY_SYSTEM -> "Revertido pelo sistema (esperado=${check.expectedValue}, lido=${check.observedValue})"
        TweakOutcome.FAILED -> "Falhou: ${errors.joinToString("; ")}"
        TweakOutcome.UNSUPPORTED -> "Não suportado"
      }
      TweakApplyResult(
        tweakId = tweakId,
        outcome = check.outcome,
        beforeValue = beforeSummary,
        afterValue = check.observedValue,
        message = msg,
        pendingDisplayConfirm = tweak.requiresDisplayConfirm && check.outcome == TweakOutcome.APPLIED,
      )
    } else {
      val outcome = if (requiredSucceeded == requiredTotal) TweakOutcome.APPLIED else TweakOutcome.FAILED
      TweakApplyResult(
        tweakId = tweakId,
        outcome = outcome,
        beforeValue = beforeSummary,
        afterValue = if (optionalSucceeded) "optional_ok" else "",
        message = if (outcome == TweakOutcome.APPLIED) "Executado" else errors.joinToString("; "),
        pendingDisplayConfirm = tweak.requiresDisplayConfirm && outcome == TweakOutcome.APPLIED,
      )
    }

    if (result.outcome == TweakOutcome.FAILED || result.outcome == TweakOutcome.REVERTED_BY_SYSTEM) {
      dao.deleteSnapshot(snapshotKey)
    } else if (optionalSucceeded) {
      // Save optionalApplied flag inside paramsJson for revert.extra onlyIfApplied
      val updatedParams = resolved + ("__optionalApplied" to "true")
      dao.getSnapshot(snapshotKey)?.let { existing ->
        dao.upsertSnapshot(existing.copy(paramsJson = JSONObject(updatedParams).toString()))
      }
    }

    if (result.pendingDisplayConfirm) {
      val delayMs = ((tweak.confirm?.seconds ?: 15).coerceAtLeast(5)) * 1000L
      scheduleDisplayAutoRevert(snapshotKey, tweakId, resolved["pkg"], delayMs)
    }

    recordAudit(
      tweakId = tweakId,
      pkg = resolved["pkg"],
      action = "apply",
      beforeValue = beforeSummary,
      afterValue = result.afterValue,
      outcome = result.outcome.wireValue,
      detail = result.message,
    )
    return result
  }

  fun confirmDisplayTweak(tweakId: String, pkg: String? = null) {
    val key = snapshotKey(tweakId, pkg)
    pendingDisplayTimers.remove(key)?.cancel()
  }

  private fun scheduleDisplayAutoRevert(snapshotKey: String, tweakId: String, pkg: String?, delayMs: Long) {
    pendingDisplayTimers.remove(snapshotKey)?.cancel()
    val job = scope.launch(Dispatchers.IO) {
      delay(delayMs)
      pendingDisplayTimers.remove(snapshotKey)
      revertTweak(tweakId, pkg, action = "auto_revert")
    }
    pendingDisplayTimers[snapshotKey] = job
  }

  suspend fun revertTweak(
    tweakId: String,
    pkg: String?,
    action: String = "revert",
  ): TweakApplyResult {
    val origTweak = findTweak(tweakId)
      ?: return TweakApplyResult(tweakId, TweakOutcome.FAILED, "", "", "Ajuste não encontrado")
    val (tweak, _) = resolveTarget(origTweak, emptyMap())
    val key = snapshotKey(tweakId, pkg)
    pendingDisplayTimers.remove(key)?.cancel()

    val snap = dao.getSnapshot(key)
    val saved = snap?.previousValue.orEmpty()
    val savedParams = parseParamsJson(snap?.paramsJson)
    if (tweak.revert.mode == "none") {
      dao.deleteSnapshot(key)
      return TweakApplyResult(tweakId, TweakOutcome.APPLIED, saved, saved, "Ação pontual sem estado persistente")
    }
    if (!shell.isAvailable()) {
      return TweakApplyResult(tweakId, TweakOutcome.UNSUPPORTED, saved, "", "Shizuku indisponível para reverter")
    }

    val resolved = runCatching {
      validator.validateAndResolve(tweak, pkg ?: snap?.pkg, savedParams, savedValue = saved)
    }.getOrElse {
      return TweakApplyResult(tweakId, TweakOutcome.FAILED, saved, "", it.message ?: "Erro nos parâmetros")
    }

    val revertCommands = buildRevertCommands(tweak, resolved, saved, savedParams["__optionalApplied"] == "true")
    var okCount = 0
    for (argv in revertCommands) {
      val deny = CommandDenylist.validate(argv)
      if (!deny.allowed) continue
      val res = shell.exec(argv)
      if (res.isSuccess) okCount++
    }

    val after = readCurrentValue(tweak, resolved)
    val outcome = if (okCount == revertCommands.size) TweakOutcome.APPLIED else TweakOutcome.PARTIAL
    dao.deleteSnapshot(key)
    recordAudit(tweakId, pkg ?: snap?.pkg, action, saved, after, outcome.wireValue, "Revertido para '$after'")
    return TweakApplyResult(tweakId, outcome, saved, after, "Revertido")
  }

  suspend fun revertAll(sessionOnly: Boolean = false): List<TweakApplyResult> {
    val snapshots = if (sessionOnly) dao.getSessionSnapshots() else dao.getAllSnapshots()
    return snapshots.map { snap ->
      revertTweak(
        tweakId = snap.tweakId,
        pkg = snap.pkg,
        action = if (sessionOnly) "watchdog_revert" else "revert",
      )
    }
  }

  suspend fun applyProfile(
    profileId: String,
    pkg: String,
    overrides: Map<String, Map<String, String>> = emptyMap(),
    sessionScoped: Boolean = false,
  ): List<TweakApplyResult> {
    val profile = catalog.profiles.firstOrNull { it.id == profileId } ?: return emptyList()
    val resolution = CommandMerger.resolveConflicts(profile.items.map { it.tweakId }, catalog.conflicts)
    val results = mutableListOf<TweakApplyResult>()

    for ((droppedId, reason) in resolution.droppedWithReason) {
      results.add(TweakApplyResult(droppedId, TweakOutcome.PARTIAL, "", "", reason))
    }

    // Merge cmd_game_set group tweaks (`gpu.game.mode`, `gpu.game.downscale`, `stable.game.fps_cap`)
    val keptItems = profile.items.filter { it.tweakId in resolution.keptIds }
    val gameSetItems = keptItems.filter { item ->
      findTweak(item.tweakId)?.merge?.group == "cmd_game_set"
    }
    val skipIds = mutableSetOf<String>()
    data class MergedTarget(
      val tweakId: String,
      val paramValue: String,
      val resolved: Map<String, String>,
      val beforeValue: String,
      val previousValue: String,
      val sessionScoped: Boolean,
    )

    if (gameSetItems.size >= 2 && shell.isAvailable()) {
      val cmdsToMerge = mutableListOf<List<String>>()
      val mergedTargets = mutableListOf<MergedTarget>()
      for (item in gameSetItems) {
        val def = findTweak(item.tweakId) ?: continue
        if (!probeTweak(def, pkg).supported) continue
        val mergedParams = item.params + overrides[item.tweakId].orEmpty()
        val resolved = runCatching { validator.validateAndResolve(def, pkg, mergedParams) }.getOrNull() ?: continue
        val stateValues = captureStateValues(def, resolved)
        val beforeValue = stateValues.values.filter { it.isNotBlank() }.joinToString(", ")
          .ifBlank { readCurrentValue(def, resolved) }
        val previousValue = if (stateValues.isNotEmpty()) JSONObject(stateValues).toString() else beforeValue
        def.apply.forEach { ac ->
          cmdsToMerge.add(validator.substituteArgv(ac.argv, resolved))
        }
        val paramVal = def.merge?.param?.let { resolved[it] }.orEmpty()
        mergedTargets.add(
          MergedTarget(
            tweakId = item.tweakId,
            paramValue = paramVal,
            resolved = resolved,
            beforeValue = beforeValue,
            previousValue = previousValue,
            sessionScoped = sessionScoped || def.sessionOnly,
          )
        )
        skipIds += item.tweakId
      }
      if (cmdsToMerge.isNotEmpty()) {
        val mergedCmds = CommandMerger.mergeCommands(cmdsToMerge)
        var allOk = true
        for (argv in mergedCmds) {
          if (CommandDenylist.validate(argv).allowed) {
            if (!shell.exec(argv).isSuccess) allOk = false
          }
        }
        val outcome = if (allOk) TweakOutcome.APPLIED else TweakOutcome.FAILED
        val now = System.currentTimeMillis()
        for (target in mergedTargets) {
          if (allOk) {
            val key = snapshotKey(target.tweakId, target.resolved["pkg"])
            if (dao.getSnapshot(key) == null) {
              dao.upsertSnapshot(
                TweakSnapshotEntity(
                  key = key,
                  tweakId = target.tweakId,
                  pkg = target.resolved["pkg"],
                  previousValue = target.previousValue,
                  paramsJson = JSONObject(target.resolved).toString(),
                  appliedAtMs = now,
                  sessionScoped = target.sessionScoped,
                )
              )
            }
          }
          val detail = "Fusão cmd game set (${target.paramValue})"
          recordAudit(
            tweakId = target.tweakId,
            pkg = target.resolved["pkg"],
            action = "apply",
            beforeValue = target.beforeValue,
            afterValue = target.paramValue,
            outcome = outcome.wireValue,
            detail = detail,
          )
          results.add(
            TweakApplyResult(
              target.tweakId,
              outcome,
              target.beforeValue,
              target.paramValue,
              detail,
            )
          )
        }
      }
    }

    for (item in keptItems) {
      if (item.tweakId in skipIds) continue
      val mergedParams = item.params + overrides[item.tweakId].orEmpty()
      results.add(applyTweak(item.tweakId, pkg, mergedParams, sessionScoped = sessionScoped))
    }
    return results
  }

  suspend fun buildCompatibilityReport(): List<ProbeResult> {
    return catalog.tweaks.map { tweak -> probeTweak(tweak, null) }
  }

  private fun buildApplyCommands(
    tweak: TweakDefinition,
    resolved: Map<String, String>,
    stateValues: Map<String, String>,
  ): List<ApplyCommand> {
    if (tweak.valueMode == "append_csv") {
      val existing = stateValues.values.firstOrNull().orEmpty().trim()
      val targetPkg = resolved["pkg"].orEmpty()
      val items = existing.split(",").map { it.trim() }.filter { it.isNotEmpty() && it != "null" }
      val nextCsv = if (targetPkg in items) items.joinToString(",") else (items + targetPkg).joinToString(",")
      val overridden = resolved + ("pkg" to nextCsv)
      return tweak.apply.map { ac ->
        ApplyCommand(validator.substituteArgv(ac.argv, overridden), ac.optional)
      }
    }
    val substituted = tweak.apply.map { ac ->
      ApplyCommand(validator.substituteArgv(ac.argv, resolved), ac.optional)
    }
    val requiredOnly = substituted.filter { !it.optional }
    val optionalOnly = substituted.filter { it.optional }
    val mergedRequired = CommandMerger.mergeCommands(requiredOnly.map { it.argv }).map { ApplyCommand(it, false) }
    return mergedRequired + optionalOnly
  }

  private suspend fun captureStateValues(
    tweak: TweakDefinition,
    resolved: Map<String, String>,
  ): Map<String, String> {
    if (tweak.state.isEmpty() || !shell.isAvailable()) return emptyMap()
    val out = linkedMapOf<String, String>()
    for (sd in tweak.state) {
      val k = stateKey(sd, resolved)
      val valStr = when (sd.kind) {
        "settings" -> {
          val res = shell.exec(listOf("settings", "get", sd.ns.orEmpty(), sd.key.orEmpty()))
          cleanSettingOutput(res.stdout)
        }
        "prop" -> {
          val res = shell.exec(listOf("getprop", sd.key.orEmpty()))
          cleanSettingOutput(res.stdout)
        }
        "device_config" -> {
          val res = shell.exec(listOf("device_config", "get", sd.ns.orEmpty(), sd.key.orEmpty()))
          cleanSettingOutput(res.stdout)
        }
        "standby_bucket" -> {
          val pkgName = validator.substituteArgv(listOf(sd.pkg ?: "{pkg}"), resolved).first()
          val res = shell.exec(listOf("am", "get-standby-bucket", pkgName))
          cleanSettingOutput(res.stdout)
        }
        "wm_size" -> {
          val res = shell.exec(listOf("wm", "size"))
          ReadBackParser.extractSnapshotValue("wm_size_override", res.stdout)
        }
        else -> ""
      }
      out[k] = valStr
    }
    return out
  }

  private fun buildRevertCommands(
    tweak: TweakDefinition,
    resolved: Map<String, String>,
    saved: String,
    optionalWasApplied: Boolean,
  ): List<List<String>> {
    val cmds = mutableListOf<List<String>>()
    if (tweak.revert.mode == "commands") {
      if (optionalWasApplied) {
        tweak.revert.commands.forEach { argv ->
          cmds.add(validator.substituteArgv(argv, resolved))
        }
      }
      return cmds
    }

    val stateMap = parseStateJson(saved)
    if (tweak.revert.template.isNotEmpty()) {
      val rawSaved = stateMap.values.firstOrNull() ?: saved
      val mapped = tweak.revert.valueMap[rawSaved] ?: tweak.revert.valueMap.values.firstOrNull() ?: "off"
      cmds.add(validator.substituteArgv(tweak.revert.template, resolved + ("mapped" to mapped)))
    } else if (tweak.state.isNotEmpty()) {
      for (sd in tweak.state) {
        val k = stateKey(sd, resolved)
        val prev = stateMap[k] ?: if (tweak.state.size == 1) saved else ""
        when (sd.kind) {
          "settings" -> {
            val ns = sd.ns.orEmpty()
            val key = sd.key.orEmpty()
            if (prev.isBlank()) {
              cmds.add(listOf("settings", "delete", ns, key))
            } else {
              cmds.add(listOf("settings", "put", ns, key, prev))
            }
          }
          "prop" -> {
            val key = sd.key.orEmpty()
            val targetVal = prev.ifBlank { tweak.revert.defaultIfEmpty ?: "" }
            cmds.add(listOf("setprop", key, targetVal))
          }
          "device_config" -> {
            val ns = sd.ns.orEmpty()
            val key = sd.key.orEmpty()
            if (prev.isBlank()) {
              cmds.add(listOf("device_config", "delete", ns, key))
            } else {
              cmds.add(listOf("device_config", "put", ns, key, prev))
            }
          }
          "standby_bucket" -> {
            val pkgName = validator.substituteArgv(listOf(sd.pkg ?: "{pkg}"), resolved).first()
            val mapped = sd.valueMap[prev] ?: prev.ifBlank { "active" }
            cmds.add(listOf("am", "set-standby-bucket", pkgName, mapped))
          }
        }
      }
    } else {
      val readArgv = tweak.read?.argv
      if (readArgv != null && readArgv.size >= 4 && readArgv[0] == "settings" && readArgv[1] == "get") {
        if (saved.isBlank()) {
          cmds.add(listOf("settings", "delete", readArgv[2], readArgv[3]))
        } else {
          cmds.add(listOf("settings", "put", readArgv[2], readArgv[3], saved))
        }
      }
    }

    for (extra in tweak.revert.extra) {
      if (!extra.onlyIfApplied || optionalWasApplied) {
        cmds.add(validator.substituteArgv(extra.argv, resolved))
      }
    }
    return cmds
  }

  private fun stateKey(sd: StateDescriptor, resolved: Map<String, String>): String =
    when (sd.kind) {
      "settings", "device_config" -> "${sd.kind}:${sd.ns.orEmpty()}:${sd.key.orEmpty()}"
      "prop" -> "prop:${sd.key.orEmpty()}"
      "standby_bucket" -> "standby_bucket:${resolved["pkg"].orEmpty()}"
      else -> sd.kind
    }

  private fun cleanSettingOutput(raw: String): String {
    val t = raw.trim()
    return if (t == "null") "" else t
  }

  private fun parseStateJson(raw: String): Map<String, String> {
    if (!raw.trim().startsWith("{")) return emptyMap()
    return runCatching {
      val obj = JSONObject(raw)
      val out = linkedMapOf<String, String>()
      val keys = obj.keys()
      while (keys.hasNext()) {
        val k = keys.next()
        out[k] = obj.optString(k, "")
      }
      out
    }.getOrDefault(emptyMap())
  }

  private suspend fun readCurrentValue(tweak: TweakDefinition, resolved: Map<String, String>): String {
    val readSpec = tweak.read ?: return ""
    if (!shell.isAvailable()) return ""
    val argv = runCatching { validator.substituteArgv(readSpec.argv, resolved) }.getOrNull() ?: return ""
    val res = shell.exec(argv)
    if (!res.isSuccess) return ""
    return ReadBackParser.extractSnapshotValue(readSpec.parser, res.stdout, resolved["pkg"])
  }

  private suspend fun recordAudit(
    tweakId: String,
    pkg: String?,
    action: String,
    beforeValue: String,
    afterValue: String,
    outcome: String,
    detail: String,
  ) {
    dao.insertAudit(
      AuditTrailEntity(
        tweakId = tweakId,
        pkg = pkg,
        action = action,
        beforeValue = beforeValue,
        afterValue = afterValue,
        outcome = outcome,
        detail = detail,
        timestampMs = System.currentTimeMillis(),
      )
    )
    dao.pruneAudit(300)
  }

  private fun parseParamsJson(raw: String?): Map<String, String> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
      val obj = JSONObject(raw)
      val out = mutableMapOf<String, String>()
      val keys = obj.keys()
      while (keys.hasNext()) {
        val k = keys.next()
        out[k] = obj.getString(k)
      }
      out
    }.getOrDefault(emptyMap())
  }

  private fun snapshotKey(tweakId: String, pkg: String?): String = "$tweakId::${pkg ?: "system"}"
}
