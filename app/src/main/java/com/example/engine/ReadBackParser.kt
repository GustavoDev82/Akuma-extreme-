package com.example.engine

import com.example.catalog.ExpectSpec
import com.example.catalog.ReadSpec
import kotlin.math.abs

enum class TweakOutcome(val wireValue: String) {
  APPLIED("applied"),
  PARTIAL("partial"),
  FAILED("failed"),
  UNSUPPORTED("unsupported"),
  REVERTED_BY_SYSTEM("reverted_by_system"),
}

data class ReadBackCheckResult(
  val outcome: TweakOutcome,
  val observedValue: String,
  val expectedValue: String,
)

object ReadBackParser {

  fun extractSnapshotValue(parser: String, stdout: String, pkg: String? = null): String {
    val trimmed = stdout.trim()
    if (trimmed.isEmpty() || trimmed == "null") return ""
    return when (parser) {
      "game_mode", "game_mode_for_pkg" -> parseDumpsysGameMode(trimmed, pkg.orEmpty()) ?: ""
      "game_config", "game_config_for_pkg" -> parseGameConfigSummary(trimmed)
      "standby_bucket" -> normalizeStandbyBucket(trimmed)
      "dexopt_status" -> parseDexoptStatus(trimmed)
      "power_fixed", "fixed_performance_mode" -> parsePowerFixed(trimmed)
      "wifi_low_latency" -> parseWifiLowLatency(trimmed)
      "wm_size", "wm_size_override" -> parseWmSize(trimmed)
      "display_preferred", "preferred_display_mode" ->
        trimmed.lines().lastOrNull { it.isNotBlank() }?.trim().orEmpty()
      else -> trimmed
    }
  }

  fun verifyExpect(stdout: String, expect: ExpectSpec?, params: Map<String, String> = emptyMap()): Boolean {
    if (expect == null) return true
    val expected = substituteExpected(expect.value, params)
    val observed = stdout.trim()
    return when (expect.op) {
      "nonempty" -> observed.isNotEmpty() && observed != "null"
      "contains" -> observed.contains(expected, ignoreCase = true)
      "numeric_equals" -> {
        val oNum = observed.toDoubleOrNull()
        val eNum = expected.toDoubleOrNull()
        if (oNum != null && eNum != null) abs(oNum - eNum) < 0.01 else normalizeSettingValue(observed) == normalizeSettingValue(expected)
      }
      "equals" -> normalizeSettingValue(observed).equals(normalizeSettingValue(expected), ignoreCase = true)
      else -> normalizeSettingValue(observed) == normalizeSettingValue(expected)
    }
  }

  fun verify(
    spec: ReadSpec,
    stdout: String,
    resolvedParams: Map<String, String>,
    applyCommandsSucceeded: Int,
    applyCommandsTotal: Int,
  ): ReadBackCheckResult {
    val pkg = resolvedParams["pkg"].orEmpty()
    val observed = extractSnapshotValue(spec.parser, stdout, pkg)
    val expect = spec.expect
    val expected = expect?.let { substituteExpected(it.value, resolvedParams) } ?: ""

    val matched = if (expect != null) {
      when {
        spec.parser == "game_config" || spec.parser == "game_config_for_pkg" ->
          parseGameConfigMatches(stdout, expected)
        spec.parser == "game_mode" || spec.parser == "game_mode_for_pkg" ->
          observed.equals(expected, ignoreCase = true)
        spec.parser == "dexopt_status" ->
          observed.contains(expected, ignoreCase = true)
        spec.parser == "power_fixed" || spec.parser == "fixed_performance_mode" ->
          observed.equals(expected, ignoreCase = true)
        spec.parser == "wifi_low_latency" ->
          observed.equals(expected, ignoreCase = true)
        spec.parser == "wm_size" || spec.parser == "wm_size_override" ->
          observed.contains(expected, ignoreCase = true)
        spec.parser == "preferred_display_mode" || spec.parser == "display_preferred" ->
          expected.split("x").all { part -> observed.contains(part, ignoreCase = true) }
        expect.op == "nonempty" ->
          observed.isNotEmpty() || stdout.trim().split(Regex("\\s+")).any { it.toIntOrNull() != null }
        expect.op == "contains" ->
          observed.contains(expected, ignoreCase = true) || stdout.contains(expected, ignoreCase = true)
        expect.op == "numeric_equals" -> {
          val oNum = observed.toDoubleOrNull()
          val eNum = expected.toDoubleOrNull()
          if (oNum != null && eNum != null) abs(oNum - eNum) < 0.01 else normalizeSettingValue(observed) == normalizeSettingValue(expected)
        }
        else -> normalizeSettingValue(observed).equals(normalizeSettingValue(expected), ignoreCase = true)
      }
    } else {
      stdout.trim().isNotEmpty()
    }

    val outcome = when {
      applyCommandsTotal > 0 && applyCommandsSucceeded == 0 -> TweakOutcome.FAILED
      matched && applyCommandsSucceeded < applyCommandsTotal -> TweakOutcome.PARTIAL
      matched -> TweakOutcome.APPLIED
      applyCommandsSucceeded > 0 -> TweakOutcome.REVERTED_BY_SYSTEM
      else -> TweakOutcome.FAILED
    }

    return ReadBackCheckResult(
      outcome = outcome,
      observedValue = observed.ifBlank { "(vazio)" },
      expectedValue = expected,
    )
  }

  private fun substituteExpected(template: String, params: Map<String, String>): String {
    var out = template
    for ((k, v) in params) {
      out = out.replace("{$k}", v)
    }
    return out
  }

  private fun normalizeSettingValue(v: String): String {
    val t = v.trim()
    if (t == "null") return ""
    return t.toDoubleOrNull()?.let { d ->
      if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()
    } ?: t
  }

  private fun parseDumpsysGameMode(output: String, pkg: String): String? {
    if (pkg.isBlank()) return null
    val lines = output.lines()
    var inPkg = false
    for (line in lines) {
      val trimmed = line.trim()
      if (line.contains(pkg)) {
        inPkg = true
      } else if (
        inPkg &&
        trimmed.isNotEmpty() &&
        !trimmed.startsWith("mode", ignoreCase = true) &&
        !trimmed.startsWith("Game mode", ignoreCase = true) &&
        Regex("^(Package|App|User\\s+\\d+)\\b", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
      ) {
        break
      }
      if (inPkg) {
        val modeMatch = Regex("mode=([a-zA-Z]+)", RegexOption.IGNORE_CASE).find(line)
        if (modeMatch != null) return modeMatch.groupValues[1].lowercase()
        val gameModeMatch = Regex("Game mode:\\s*([a-zA-Z]+)", RegexOption.IGNORE_CASE).find(line)
        if (gameModeMatch != null) return gameModeMatch.groupValues[1].lowercase()
        val numMatch = Regex("mode\\s*[:=]\\s*(\\d)").find(line)
        if (numMatch != null) {
          return when (numMatch.groupValues[1]) {
            "2" -> "performance"
            "3" -> "battery"
            else -> "standard"
          }
        }
      }
    }
    return null
  }

  private fun parseGameConfigSummary(output: String): String {
    return output.lines()
      .firstOrNull { it.contains("mode=", true) || it.contains("downscale", true) || it.contains("fps", true) }
      ?.trim()
      .orEmpty()
  }

  private fun parseGameConfigMatches(output: String, expected: String): Boolean {
    if (expected.isBlank()) return output.isNotBlank()
    return expected.split(",").all { token ->
      val t = token.trim()
      t.isEmpty() || output.contains(t, ignoreCase = true)
    }
  }

  private fun normalizeStandbyBucket(raw: String): String {
    val t = raw.trim().lowercase()
    return when (t) {
      "5", "10" -> "10"
      "20" -> "20"
      "30" -> "30"
      "40" -> "40"
      "45" -> "45"
      else -> t
    }
  }

  private fun parseDexoptStatus(output: String): String {
    val m = Regex("status=([a-zA-Z0-9_-]+)").find(output)
    return m?.groupValues?.get(1) ?: ""
  }

  private fun parsePowerFixed(output: String): String {
    val line = output.lines().firstOrNull { it.contains("FixedPerformanceMode", ignoreCase = true) }
      ?: return ""
    return if (line.contains("true", ignoreCase = true) || line.contains("enabled", ignoreCase = true)) {
      "true"
    } else {
      "false"
    }
  }

  private fun parseWifiLowLatency(output: String): String {
    val line = output.lines().firstOrNull {
      it.contains("low latency", ignoreCase = true) || it.contains("LowLatency", ignoreCase = true)
    } ?: return ""
    return if (line.contains("true", ignoreCase = true) || line.contains("enabled", ignoreCase = true)) {
      "enabled"
    } else {
      "disabled"
    }
  }

  private fun parseWmSize(output: String): String {
    val overrideLine = output.lines().firstOrNull { it.contains("Override size:", ignoreCase = true) }
    val targetLine = overrideLine ?: output.lines().firstOrNull { it.contains("Physical size:", ignoreCase = true) }
    return targetLine?.substringAfter(":")?.trim().orEmpty()
  }
}
