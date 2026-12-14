package com.example.shizuku

/**
 * Strict denylist enforced in BOTH the Kotlin engine and inside the Shizuku UserService.
 * Never allows root escalation, shell wrappers, destructive commands, system partition writes,
 * accessibility hijacking, or thermal/temperature tampering.
 */
object CommandDenylist {

  private val blockedBinaries = setOf(
    "su", "tsu", "magisk", "busybox",
    "sh", "bash", "ash", "dash", "zsh",
    "rm", "rmdir", "dd", "mkfs", "mount", "umount",
    "reboot", "shutdown", "poweroff",
    "chmod", "chown", "chcon",
    "insmod", "rmmod", "modprobe",
  )

  private val forbiddenTokens = listOf("|", ";", "&&", "||", "`", "$(", ">", "<", "\n", "\r")

  private val blockedReadOnlyPrefixes = listOf(
    "/sys", "/proc", "/data", "/vendor", "/system",
    "/system_ext", "/product", "/odm", "/apex",
    "/mnt", "/storage", "/sdcard", "/cache", "/dev",
  )

  private val blockedPmSubcommands = setOf(
    "clear", "trim-caches", "uninstall", "disable", "disable-user", "hide"
  )

  private val blockedSettingsKeys = setOf(
    "enabled_accessibility_services",
    "enabled_notification_listeners",
  )

  data class ValidationResult(val allowed: Boolean, val reason: String? = null)

  fun validate(argv: List<String>): ValidationResult {
    if (argv.isEmpty()) {
      return ValidationResult(false, "Comando vazio")
    }
    val bin = argv[0].substringAfterLast('/').trim()
    if (bin.isEmpty()) {
      return ValidationResult(false, "Binário inválido")
    }
    if (bin in blockedBinaries) {
      return ValidationResult(false, "Binário proibido pela denylist: $bin")
    }

    for (arg in argv) {
      for (tok in forbiddenTokens) {
        if (arg.contains(tok)) {
          return ValidationResult(false, "Caractere de shell proibido no argumento")
        }
      }
      if (arg.contains("..")) {
        return ValidationResult(false, "Path traversal proibido no argumento: $arg")
      }
    }

    val positionalArgs = argv.drop(1).filterNot { it.startsWith("-") }

    // Block pm destructive subcommands even if preceded by flags
    if (bin == "pm") {
      val sub = positionalArgs.firstOrNull().orEmpty()
      if (sub in blockedPmSubcommands) {
        return ValidationResult(false, "Subcomando pm proibido: $sub")
      }
    }

    // Block setprop on ro.*, persist.*, and thermal spoofing props even if preceded by flags
    if (bin == "setprop") {
      val propRaw = positionalArgs.firstOrNull().orEmpty()
      val prop = propRaw.lowercase()
      if (prop.startsWith("ro.") || prop.startsWith("persist.") || prop.contains("thermal")) {
        return ValidationResult(false, "Propriedade protegida pela denylist: $propRaw")
      }
    }

    // Block accessibility service hijacking and notification listener abuse
    if (
      bin == "settings" &&
      argv.any { it.lowercase() in blockedSettingsKeys }
    ) {
      return ValidationResult(false, "Alteração de serviço protegido proibida")
    }

    // Allow strictly read-only `df /data`, block any other protected path access
    val isAllowedDfData = bin == "df" && argv.size == 2 && argv[1].replace(Regex("/+"), "/") == "/data"
    if (!isAllowedDfData) {
      for (arg in argv) {
        val normalized = arg.replace(Regex("/+"), "/")
        if (blockedReadOnlyPrefixes.any { prefix -> normalized == prefix || normalized.startsWith("$prefix/") }) {
          return ValidationResult(false, "Acesso direto a caminho protegido proibido: $arg")
        }
      }
    }

    return ValidationResult(true)
  }
}
