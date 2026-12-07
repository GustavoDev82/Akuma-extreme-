package com.example

import com.example.catalog.CatalogRepository
import com.example.catalog.TweakCategory
import com.example.shizuku.CommandDenylist
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogValidationTest {

  private fun resolveAssetFile(relativePath: String): File {
    val candidates = listOf(
      File("app/src/main/assets/$relativePath"),
      File("src/main/assets/$relativePath"),
    )
    return candidates.firstOrNull { it.exists() }
      ?: error("Asset file not found: $relativePath (cwd=${File(".").absolutePath})")
  }

  @Test
  fun catalogIntegrityAndPolicyValidation() {
    val catalogFile = resolveAssetFile(CatalogRepository.CATALOG_PATH)
    val shaFile = resolveAssetFile(CatalogRepository.HASH_PATH)

    val jsonBytes = catalogFile.readBytes()
    val expectedSha = shaFile.readText().trim().lowercase()
    val actualSha = CatalogRepository.sha256Hex(jsonBytes)
    assertEquals("Catalog SHA-256 must match catalog.sha256", expectedSha, actualSha)

    @Suppress("UNCHECKED_CAST")
    val root = JsonReader(String(jsonBytes, Charsets.UTF_8)).readValue() as Map<String, Any?>
    assertEquals(1, (root["schemaVersion"] as Number).toInt())

    @Suppress("UNCHECKED_CAST")
    val categories = root["categories"] as List<Map<String, Any?>>
    assertEquals(7, categories.size)

    @Suppress("UNCHECKED_CAST")
    val profiles = root["profiles"] as List<Map<String, Any?>>
    assertEquals(4, profiles.size)
    assertEquals(
      listOf("economia", "equilibrado", "desempenho", "personalizado"),
      profiles.map { it["id"] as String },
    )

    @Suppress("UNCHECKED_CAST")
    val tweaks = root["tweaks"] as List<Map<String, Any?>>
    assertEquals(37, tweaks.size)

    for (cat in TweakCategory.entries) {
      val count = tweaks.count { it["category"] == cat.id }
      assertTrue("Category ${cat.id} must have >= 4 tweaks, found $count", count >= 4)
    }

    val knownSystemPlaceholders = setOf("pkg", "hz", "w", "h", "layer", "saved", "mapped")
    val placeholderRegex = Regex("\\{([a-zA-Z_]+)\\}")

    for (tweak in tweaks) {
      val id = tweak["id"] as String
      assertFalse("Tweak $id must start unvalidated", tweak["validated"] as Boolean)

      val probe = (tweak["probe"] as? List<*>) ?: emptyList<Any?>()
      val read = tweak["read"] as? Map<*, *>
      val reads = (tweak["reads"] as? List<*>) ?: emptyList<Any?>()
      val ref = tweak["ref"] as? String
      assertTrue(
        "Tweak $id must have probe, read, reads, or ref",
        probe.isNotEmpty() || read != null || reads.isNotEmpty() || !ref.isNullOrBlank(),
      )

      val revert = tweak["revert"] as? Map<*, *>
      val revertMode = revert?.get("mode") as? String ?: "none"
      assertTrue(
        "Tweak $id must have valid revert mode",
        revertMode in setOf("restore_state", "commands", "none"),
      )

      val applyRaw = (tweak["apply"] as? List<*>) ?: emptyList<Any?>()
      val applyCmds = applyRaw.map { entry ->
        when (entry) {
          is List<*> -> entry.map { it.toString() }
          is Map<*, *> -> (entry["argv"] as List<*>).map { it.toString() }
          else -> emptyList()
        }
      }
      val probeCmds = probe.mapNotNull { entry ->
        when (entry) {
          is List<*> -> entry.map { it.toString() }
          is Map<*, *> -> (entry["argv"] as? List<*>)?.map { it.toString() }
          else -> null
        }
      }
      val revertCmds = ((revert?.get("commands") as? List<*>) ?: emptyList<Any?>()).map { row ->
        (row as List<*>).map { it.toString() }
      }
      val readCmds = buildList {
        (read?.get("argv") as? List<*>)?.let { add(it.map { s -> s.toString() }) }
        for (r in reads) {
          val rm = r as? Map<*, *> ?: continue
          (rm["argv"] as? List<*>)?.let { add(it.map { s -> s.toString() }) }
        }
      }

      for (argv in probeCmds + applyCmds + revertCmds + readCmds) {
        val check = CommandDenylist.validate(argv)
        assertTrue("Denylist rejected catalog cmd in $id: ${check.reason}", check.allowed)
        for (arg in argv) {
          assertFalse("Catalog must never reference su", arg == "su")
          assertFalse("Catalog must never reference magisk", arg.contains("magisk", ignoreCase = true))
        }
      }

      val params = (tweak["params"] as? Map<*, *>) ?: emptyMap<Any?, Any?>()
      val computed = (tweak["computed"] as? Map<*, *>) ?: emptyMap<Any?, Any?>()
      for (argv in applyCmds) {
        for (arg in argv) {
          for (m in placeholderRegex.findAll(arg)) {
            val key = m.groupValues[1]
            assertTrue(
              "Undefined placeholder {$key} in $id",
              key in knownSystemPlaceholders || params.containsKey(key) || computed.containsKey(key),
            )
          }
        }
      }
    }

    assertNotNull(tweaks.firstOrNull { it["id"] == "shaders.warmup.measure" })
    val artTweak = tweaks.first { it["id"] == "cpu.art.compile" }
    assertEquals(600_000L, (artTweak["timeoutMs"] as Number).toLong())
  }

  private class JsonReader(private val src: String) {
    private var idx = 0

    fun readValue(): Any? {
      skipWs()
      if (idx >= src.length) error("Unexpected EOF")
      return when (val ch = src[idx]) {
        '{' -> readObject()
        '[' -> readArray()
        '"' -> readString()
        't', 'f' -> readBoolean()
        'n' -> readNull()
        '-', in '0'..'9' -> readNumber()
        else -> error("Unexpected char '$ch' at $idx")
      }
    }

    private fun readObject(): Map<String, Any?> {
      idx++ // '{'
      val map = linkedMapOf<String, Any?>()
      skipWs()
      if (idx < src.length && src[idx] == '}') {
        idx++
        return map
      }
      while (true) {
        skipWs()
        val key = readString()
        skipWs()
        require(src[idx] == ':') { "Expected ':' at $idx" }
        idx++
        val value = readValue()
        map[key] = value
        skipWs()
        when (src[idx]) {
          ',' -> idx++
          '}' -> {
            idx++
            return map
          }
          else -> error("Expected ',' or '}' at $idx")
        }
      }
    }

    private fun readArray(): List<Any?> {
      idx++ // '['
      val list = mutableListOf<Any?>()
      skipWs()
      if (idx < src.length && src[idx] == ']') {
        idx++
        return list
      }
      while (true) {
        list.add(readValue())
        skipWs()
        when (src[idx]) {
          ',' -> idx++
          ']' -> {
            idx++
            return list
          }
          else -> error("Expected ',' or ']' at $idx")
        }
      }
    }

    private fun readString(): String {
      require(src[idx] == '"') { "Expected '\"' at $idx" }
      idx++
      val sb = StringBuilder()
      while (idx < src.length) {
        when (val ch = src[idx++]) {
          '"' -> return sb.toString()
          '\\' -> {
            val esc = src[idx++]
            when (esc) {
              '"', '\\', '/' -> sb.append(esc)
              'b' -> sb.append('\b')
              'f' -> sb.append('\u000C')
              'n' -> sb.append('\n')
              'r' -> sb.append('\r')
              't' -> sb.append('\t')
              'u' -> {
                val hex = src.substring(idx, idx + 4)
                sb.append(hex.toInt(16).toChar())
                idx += 4
              }
              else -> error("Invalid escape \\$esc")
            }
          }
          else -> sb.append(ch)
        }
      }
      error("Unterminated string")
    }

    private fun readBoolean(): Boolean {
      return if (src.startsWith("true", idx)) {
        idx += 4
        true
      } else {
        require(src.startsWith("false", idx)) { "Invalid boolean at $idx" }
        idx += 5
        false
      }
    }

    private fun readNull(): Any? {
      require(src.startsWith("null", idx)) { "Invalid null at $idx" }
      idx += 4
      return null
    }

    private fun readNumber(): Number {
      val start = idx
      if (src[idx] == '-') idx++
      while (idx < src.length && src[idx] in '0'..'9') idx++
      var isFloat = false
      if (idx < src.length && src[idx] == '.') {
        isFloat = true
        idx++
        while (idx < src.length && src[idx] in '0'..'9') idx++
      }
      if (idx < src.length && (src[idx] == 'e' || src[idx] == 'E')) {
        isFloat = true
        idx++
        if (idx < src.length && (src[idx] == '+' || src[idx] == '-')) idx++
        while (idx < src.length && src[idx] in '0'..'9') idx++
      }
      val raw = src.substring(start, idx)
      return if (isFloat) raw.toDouble() else raw.toLong()
    }

    private fun skipWs() {
      while (idx < src.length && src[idx].isWhitespace()) idx++
    }
  }
}
