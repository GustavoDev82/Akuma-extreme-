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

  private val blockedReadOnlyPrefixes = listOf("/sys", "/proc", "/data", "/vendor", "/system")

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
    }

    // Block pm destructive subcommands
    if (bin == "pm" && argv.size >= 2) {
      val sub = argv[1]
      if (sub in setOf("clear", "trim-caches", "uninstall", "disable", "disable-user", "hide")) {
        return ValidationResult(false, "Subcomando pm proibido: $sub")
      }
    }

    // Block setprop on ro.*, persist.*, and thermal spoofing props
    if (bin == "setprop" && argv.size >= 2) {
      val prop = argv[1].lowercase()
      if (prop.startsWith("ro.") || prop.startsWith("persist.") || prop.contains("thermal")) {
        return ValidationResult(false, "Propriedade protegida pela denylist: ${argv[1]}")
      }
    }

    // Block accessibility service hijacking and notification listener abuse
    if (
      bin == "settings" &&
      (argv.contains("enabled_accessibility_services") || argv.contains("enabled_notification_listeners"))
    ) {
      return ValidationResult(false, "Alteração de serviço protegido proibida")
    }

    // Allow strictly read-only `df /data`, block any other /sys, /proc, /data path access
    val isAllowedDfData = bin == "df" && argv.size == 2 && argv[1] == "/data"
    if (!isAllowedDfData) {
      for (i in argv.indices) {
        val arg = argv[i]
        if (blockedReadOnlyPrefixes.any { prefix -> arg == prefix || arg.startsWith("$prefix/") }) {
          return ValidationResult(false, "Acesso direto a caminho protegido proibido: $arg")
        }
      }
    }

    return ValidationResult(true)
  }
}
