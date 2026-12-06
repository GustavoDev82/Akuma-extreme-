package com.example.engine

import com.example.catalog.ConflictRule

/**
 * Resolves profile conflicts from engineRules (e.g., fps.refresh.peak_aosp and
 * fps.refresh.xiaomi_user_rate vs stable.refresh.lock) and merges compatible commands
 * sharing the same merge.group (`cmd game set`).
 */
object CommandMerger {

  data class ProfileConflictResolution(
    val keptIds: List<String>,
    val droppedWithReason: Map<String, String>,
  )

  private val defaultConflicts = listOf(
    ConflictRule("fps.refresh.peak_aosp", "stable.refresh.lock", "stable.refresh.lock"),
    ConflictRule("fps.refresh.xiaomi_user_rate", "stable.refresh.lock", "stable.refresh.lock"),
  )

  fun resolveConflicts(
    tweakIds: List<String>,
    conflicts: List<ConflictRule> = defaultConflicts,
  ): ProfileConflictResolution {
    val activeRules = if (conflicts.isEmpty()) defaultConflicts else conflicts
    val dropped = mutableMapOf<String, String>()
    val idSet = tweakIds.toSet()

    for (rule in activeRules) {
      if (rule.a in idSet && rule.b in idSet) {
        val loser = if (rule.winner == rule.a) rule.b else rule.a
        dropped[loser] = "Conflito com ${rule.winner} (estabilidade prevalece)"
      }
    }

    val kept = tweakIds.filter { it !in dropped }
    return ProfileConflictResolution(kept, dropped)
  }

  /**
   * Merges multiple `cmd game set --mode <m> ... <pkg>` invocations (or `cmd game mode <m> <pkg>`
   * combined with `cmd game set`) for the same package into a single `cmd game set` argv.
   */
  fun mergeCommands(commands: List<List<String>>): List<List<String>> {
    val merged = mutableListOf<List<String>>()
    val gameSetByPkg = linkedMapOf<String, LinkedHashMap<String, String>>()
    val standaloneModeByPkg = linkedMapOf<String, String>()

    for (cmd in commands) {
      if (cmd.size >= 5 && cmd[0] == "cmd" && cmd[1] == "game" && cmd[2] == "set") {
        val pkg = cmd.last()
        val flags = gameSetByPkg.getOrPut(pkg) { linkedMapOf() }
        var i = 3
        while (i < cmd.size - 1) {
          val flag = cmd[i]
          if (flag.startsWith("--") && i + 1 < cmd.size - 1) {
            flags[flag] = cmd[i + 1]
            i += 2
          } else {
            i += 1
          }
        }
      } else if (cmd.size == 5 && cmd[0] == "cmd" && cmd[1] == "game" && cmd[2] == "mode") {
        standaloneModeByPkg[cmd[4]] = cmd[3]
      } else {
        merged.add(cmd)
      }
    }

    for ((pkg, mode) in standaloneModeByPkg) {
      val setFlags = gameSetByPkg[pkg]
      if (setFlags != null) {
        setFlags.putIfAbsent("--mode", mode)
      } else {
        merged.add(listOf("cmd", "game", "mode", mode, pkg))
      }
    }

    for ((pkg, flags) in gameSetByPkg) {
      val combined = mutableListOf("cmd", "game", "set")
      for ((k, v) in flags) {
        combined.add(k)
        combined.add(v)
      }
      combined.add(pkg)
      merged.add(combined)
    }

    return merged
  }
}
