package com.example.catalog

enum class TweakCategory(val id: String) {
  GPU("GPU"),
  CPU("CPU"),
  TOQUE("TOQUE"),
  MOTOR("MOTOR"),
  FPS_AUMENTAR("FPS_AUMENTAR"),
  FPS_ESTABILIZAR("FPS_ESTABILIZAR"),
  SHADERS("SHADERS");

  companion object {
    fun fromId(id: String): TweakCategory? = entries.firstOrNull { it.id == id }
  }
}

data class CategoryMeta(
  val id: String,
  val icon: String,
  val titlePt: String,
  val titleEn: String,
  val notePt: String,
  val noteEn: String,
)

data class ConflictRule(
  val a: String,
  val b: String,
  val winner: String,
)

data class ParamSpec(
  val name: String,
  val type: String, // "enum", "game", "derived", "range", "display_hz", "display_w", "display_h", "layer"
  val values: List<String> = emptyList(),
  val from: String? = null,
  val fallback: List<String> = emptyList(),
  val min: Double? = null,
  val max: Double? = null,
  val step: Double? = null,
  val defaultValue: String? = null,
)

data class ExpectSpec(
  val op: String, // "equals", "numeric_equals", "contains", "nonempty"
  val value: String = "",
)

data class ProbeStep(
  val argv: List<String>,
  val expect: ExpectSpec? = null,
)

data class ReadSpec(
  val argv: List<String>,
  val parser: String = "raw",
  val expect: ExpectSpec? = null,
  val fixtureCapture: Boolean = false,
)

data class StateDescriptor(
  val kind: String, // "settings", "prop", "device_config", "standby_bucket", "wm_size", "preferred_display_mode"
  val ns: String? = null,
  val key: String? = null,
  val pkg: String? = null,
  val valueMap: Map<String, String> = emptyMap(),
)

data class ApplyCommand(
  val argv: List<String>,
  val optional: Boolean = false,
)

data class RevertExtra(
  val argv: List<String>,
  val onlyIfApplied: Boolean = true,
)

data class RevertSpec(
  val mode: String, // "commands", "restore_state", "none"
  val commands: List<List<String>> = emptyList(),
  val template: List<String> = emptyList(),
  val valueMap: Map<String, String> = emptyMap(),
  val defaultIfEmpty: String? = null,
  val extra: List<RevertExtra> = emptyList(),
)

data class MergeSpec(
  val group: String,
  val base: List<String>,
  val flag: String,
  val param: String,
  val tail: List<String>,
  val requiresMode: String? = null,
)

data class ConfirmSpec(
  val seconds: Int = 0,
  val autoRevert: Boolean = false,
  val messagePt: String = "",
  val messageEn: String = "",
)

data class RequiresSpec(
  val charging: Boolean = false,
  val thermalMax: String? = null,
)

data class TweakDefinition(
  val id: String,
  val category: TweakCategory,
  val type: String, // "setting", "diagnostic", "action", "readonly", "ref", "measure"
  val titlePt: String,
  val titleEn: String,
  val summaryPt: String,
  val summaryEn: String,
  val notesPt: String = "",
  val notesEn: String = "",
  val guidePt: String = "",
  val guideEn: String = "",
  val scope: String, // "game" or "system"
  val privilege: String, // "shizuku" or "none"
  val risk: String, // "low", "med", "high"
  val minSdk: Int,
  val oem: List<String>,
  val confidence: String, // "alta", "media", "média", "baixa"
  val validated: Boolean,
  val experimental: Boolean = false,
  val sessionOnly: Boolean = false,
  val restartApp: Boolean = false,
  val timeoutMs: Long = 5000L,
  val requires: RequiresSpec? = null,
  val confirm: ConfirmSpec? = null,
  val params: Map<String, ParamSpec> = emptyMap(),
  val computed: Map<String, String> = emptyMap(),
  val state: List<StateDescriptor> = emptyList(),
  val valueMode: String? = null,
  val onExisting: String? = null,
  val probe: List<ProbeStep> = emptyList(),
  val apply: List<ApplyCommand> = emptyList(),
  val read: ReadSpec? = null,
  val reads: List<ReadSpec> = emptyList(),
  val revert: RevertSpec = RevertSpec("none"),
  val merge: MergeSpec? = null,
  val ref: String? = null,
  val refParams: Map<String, String> = emptyMap(),
  val resultSource: String? = null,
) {
  val diagnostic: Boolean get() = type == "diagnostic"
  val requiresDisplayConfirm: Boolean get() = confirm?.autoRevert == true
  val detailNotePt: String get() = listOf(notesPt, guidePt).filter { it.isNotBlank() }.joinToString("\n")
  val detailNoteEn: String get() = listOf(notesEn, guideEn).filter { it.isNotBlank() }.joinToString("\n")
  val revertType: String get() = revert.mode
  val revertCommands: List<List<String>> get() = revert.commands
  val icon: String
    get() = when {
      id.contains("wifi") || id.contains("net") -> "wifi"
      category == TweakCategory.GPU -> "gpu"
      category == TweakCategory.CPU -> "cpu"
      category == TweakCategory.TOQUE -> "touch"
      category == TweakCategory.FPS_AUMENTAR -> "fps"
      category == TweakCategory.FPS_ESTABILIZAR -> "fps"
      else -> "tune"
    }
}

data class ProfileItemSpec(
  val tweakId: String,
  val params: Map<String, String> = emptyMap(),
)

data class ProfileDefinition(
  val id: String,
  val titlePt: String,
  val titleEn: String,
  val items: List<ProfileItemSpec>,
  val userDefined: Boolean = false,
)

data class CatalogBundle(
  val version: Int,
  val catalogVersion: String,
  val sha256: String,
  val verified: Boolean,
  val categories: List<CategoryMeta>,
  val conflicts: List<ConflictRule>,
  val tweaks: List<TweakDefinition>,
  val profiles: List<ProfileDefinition>,
)
