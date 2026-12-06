package com.example.engine

import com.example.catalog.ParamSpec
import com.example.catalog.TweakDefinition
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

data class DisplayModeInfo(
  val width: Int,
  val height: Int,
  val refreshHz: Int,
)

class ParameterValidationException(message: String) : IllegalArgumentException(message)

class ParameterValidator(
  private val packageExists: (String) -> Boolean,
  private val supportedModesProvider: () -> List<DisplayModeInfo>,
  private val surfaceFlingerLayersProvider: () -> List<String> = { emptyList() },
) {

  fun validateAndResolve(
    tweak: TweakDefinition,
    pkg: String?,
    rawParams: Map<String, String>,
    savedValue: String? = null,
    overrideLayer: String? = null,
  ): Map<String, String> {
    val resolved = mutableMapOf<String, String>()
    val needsPkg = tweak.scope == "game" ||
      tweak.params["pkg"]?.type == "game" ||
      usesPlaceholder(tweak, "{pkg}")
    if (needsPkg) {
      val targetPkg = (pkg ?: rawParams["pkg"]).orEmpty().trim()
      validatePackageName(targetPkg)
      resolved["pkg"] = targetPkg
    }

    val modes = supportedModesProvider()

    for ((name, spec) in tweak.params) {
      if (name == "pkg" && spec.type == "game") continue
      if (spec.type == "derived") {
        val layer = (overrideLayer ?: rawParams[name]).orEmpty().trim()
        if (layer.isNotEmpty()) {
          validateLayer(layer)
          resolved[name] = layer
        }
        continue
      }
      val rawInput = rawParams[name] ?: spec.defaultValue ?: when (spec.from) {
        "display.supportedRefreshRates" -> modes.maxOfOrNull { it.refreshHz }?.toString()
        "game.supportedFps" -> spec.fallback.firstOrNull { it == "60" } ?: spec.fallback.lastOrNull()
        else -> null
      } ?: throw ParameterValidationException("Parâmetro obrigatório ausente: $name")

      resolved[name] = validateParam(name, spec, rawInput, modes)
    }

    // Resolve computed expressions such as `even(display.physicalWidth*{resolutionScale})`
    if (tweak.computed.isNotEmpty()) {
      val physMode = modes.maxByOrNull { it.width.toLong() * it.height.toLong() }
      val physW = physMode?.width ?: 1080
      val physH = physMode?.height ?: 2400
      for ((key, expr) in tweak.computed) {
        resolved[key] = evaluateComputed(expr, physW, physH, resolved)
      }
    }

    if (usesPlaceholder(tweak, "{hz}") && !resolved.containsKey("hz")) {
      val rawHz = rawParams["hz"] ?: throw ParameterValidationException("Taxa hz ausente")
      resolved["hz"] = validateDisplayHz(rawHz, modes)
    }
    if (usesPlaceholder(tweak, "{w}") && !resolved.containsKey("w")) {
      val rawW = rawParams["w"] ?: throw ParameterValidationException("Largura w ausente")
      val w = rawW.toIntOrNull() ?: throw ParameterValidationException("Largura w inválida: $rawW")
      if (modes.isNotEmpty() && modes.none { it.width == w || isScaledRes(w, it.width) }) {
        throw ParameterValidationException("Largura w não suportada pelo display: $w")
      }
      resolved["w"] = w.toString()
    }
    if (usesPlaceholder(tweak, "{h}") && !resolved.containsKey("h")) {
      val rawH = rawParams["h"] ?: throw ParameterValidationException("Altura h ausente")
      val h = rawH.toIntOrNull() ?: throw ParameterValidationException("Altura h inválida: $rawH")
      if (modes.isNotEmpty() && modes.none { it.height == h || isScaledRes(h, it.height) }) {
        throw ParameterValidationException("Altura h não suportada pelo display: $h")
      }
      resolved["h"] = h.toString()
    }
    if (usesPlaceholder(tweak, "{layer}") && !resolved.containsKey("layer")) {
      val layer = (overrideLayer ?: rawParams["layer"]).orEmpty().trim()
      validateLayer(layer)
      resolved["layer"] = layer
    }
    if (savedValue != null) {
      resolved["saved"] = savedValue
    }

    return resolved
  }

  fun validatePackageName(pkg: String) {
    if (!PKG_REGEX.matches(pkg)) {
      throw ParameterValidationException("Nome de pacote inválido: $pkg")
    }
    if (!packageExists(pkg)) {
      throw ParameterValidationException("Pacote não encontrado no dispositivo: $pkg")
    }
  }

  fun substituteArgv(template: List<String>, resolved: Map<String, String>): List<String> {
    return template.map { token ->
      var out = token
      for ((k, v) in resolved) {
        out = out.replace("{$k}", v)
      }
      if (PLACEHOLDER_REGEX.containsMatchIn(out)) {
        throw ParameterValidationException("Placeholder não resolvido em argumento: $out")
      }
      out
    }
  }

  private fun evaluateComputed(
    expr: String,
    physW: Int,
    physH: Int,
    resolved: Map<String, String>,
  ): String {
    return when {
      expr == "display.currentPhysicalWidth" -> physW.toString()
      expr == "display.currentPhysicalHeight" -> physH.toString()
      expr.startsWith("even(") && expr.endsWith(")") -> {
        val inner = expr.removePrefix("even(").removeSuffix(")")
        val scale = resolved["resolutionScale"]?.toDoubleOrNull() ?: 0.8
        val base = when {
          inner.contains("physicalWidth") -> physW.toDouble()
          inner.contains("physicalHeight") -> physH.toDouble()
          else -> throw ParameterValidationException("Expressão computed desconhecida: $expr")
        }
        val scaled = base * scale
        val evenInt = ((scaled / 2.0).roundToInt() * 2).coerceAtLeast(2)
        evenInt.toString()
      }
      else -> throw ParameterValidationException("Expressão computed não suportada: $expr")
    }
  }

  private fun validateParam(
    name: String,
    spec: ParamSpec,
    value: String,
    modes: List<DisplayModeInfo>,
  ): String {
    return when (spec.type) {
      "enum" -> {
        when (spec.from) {
          "display.supportedRefreshRates" -> {
            val resolvedHz = if (value == "max_supported") {
              (modes.maxOfOrNull { it.refreshHz } ?: 60).toString()
            } else {
              value
            }
            validateDisplayHz(resolvedHz, modes)
          }
          "game.supportedFps" -> {
            val allowed = spec.fallback.ifEmpty { listOf("30", "45", "60", "90", "120") }
            val maxDisplayHz = modes.maxOfOrNull { it.refreshHz } ?: 120
            val resolvedFps = if (value == "game_target") {
              val candidates = allowed.mapNotNull { it.toIntOrNull() }.filter { it <= maxDisplayHz }
              (candidates.firstOrNull { it == 60 } ?: candidates.maxOrNull() ?: 60).toString()
            } else {
              value
            }
            if (resolvedFps !in allowed) {
              throw ParameterValidationException("FPS '$resolvedFps' fora das opções permitidas para $name")
            }
            resolvedFps
          }
          else -> {
            if (spec.values.isNotEmpty() && value !in spec.values) {
              throw ParameterValidationException("Valor '$value' fora do enum permitido para $name")
            }
            value
          }
        }
      }
      "range" -> {
        val num = value.toDoubleOrNull()
          ?: throw ParameterValidationException("Valor numérico inválido para $name: $value")
        val min = spec.min ?: Double.NEGATIVE_INFINITY
        val max = spec.max ?: Double.POSITIVE_INFINITY
        if (num < min || num > max) {
          throw ParameterValidationException("Valor $num fora do intervalo [$min, $max] para $name")
        }
        spec.step?.let { step ->
          if (step > 0.0) {
            val steps = round((num - min) / step)
            val reconstructed = min + steps * step
            if (abs(reconstructed - num) > 1e-4) {
              throw ParameterValidationException("Valor $num não respeita passo $step para $name")
            }
          }
        }
        if (num % 1.0 == 0.0 && (spec.step == null || spec.step >= 1.0)) {
          num.toInt().toString()
        } else {
          value
        }
      }
      "display_hz" -> validateDisplayHz(value, modes)
      "display_w" -> {
        val w = value.toIntOrNull() ?: throw ParameterValidationException("Largura inválida: $value")
        if (modes.isNotEmpty() && modes.none { it.width == w || isScaledRes(w, it.width) }) {
          throw ParameterValidationException("Largura $w não compatível com o display")
        }
        w.toString()
      }
      "display_h" -> {
        val h = value.toIntOrNull() ?: throw ParameterValidationException("Altura inválida: $value")
        if (modes.isNotEmpty() && modes.none { it.height == h || isScaledRes(h, it.height) }) {
          throw ParameterValidationException("Altura $h não compatível com o display")
        }
        h.toString()
      }
      else -> throw ParameterValidationException("Tipo de parâmetro desconhecido: ${spec.type}")
    }
  }

  private fun validateDisplayHz(rawHz: String, modes: List<DisplayModeInfo>): String {
    val hz = rawHz.toIntOrNull()
      ?: throw ParameterValidationException("Taxa de atualização inválida: $rawHz")
    if (modes.isNotEmpty() && modes.none { it.refreshHz == hz }) {
      throw ParameterValidationException("Taxa ${hz}Hz não informada pelo display")
    }
    return hz.toString()
  }

  private fun validateLayer(layer: String) {
    if (layer.isBlank() || layer.length > 256 || FORBIDDEN_LAYER_CHARS.containsMatchIn(layer)) {
      throw ParameterValidationException("Camada SurfaceFlinger inválida")
    }
    val validLayers = surfaceFlingerLayersProvider()
    if (validLayers.isNotEmpty() && layer !in validLayers) {
      throw ParameterValidationException("Camada não listada pelo SurfaceFlinger: $layer")
    }
  }

  private fun isScaledRes(candidate: Int, physical: Int): Boolean {
    if (physical <= 0 || candidate <= 0 || candidate > physical) return false
    val ratio = candidate.toDouble() / physical.toDouble()
    return ratio in 0.5..1.0
  }

  private fun usesPlaceholder(tweak: TweakDefinition, placeholder: String): Boolean {
    return tweak.apply.any { cmd -> cmd.argv.any { it.contains(placeholder) } } ||
      tweak.probe.any { step -> step.argv.any { it.contains(placeholder) } } ||
      (tweak.read?.argv?.any { it.contains(placeholder) } == true) ||
      tweak.revert.commands.flatten().any { it.contains(placeholder) }
  }

  companion object {
    val PKG_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
    private val PLACEHOLDER_REGEX = Regex("\\{[a-zA-Z_]+\\}")
    private val FORBIDDEN_LAYER_CHARS = Regex("[|;&`><\\n\\r]")
  }
}
