package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.catalog.CatalogRepository
import com.example.catalog.TweakCategory
import com.example.shizuku.CommandDenylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CatalogValidationTest {

  @Test
  fun catalogIntegrityAndPolicyValidation() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    val bundle = CatalogRepository(ctx).loadCatalog()

    assertTrue("Catalog SHA-256 must verify", bundle.verified)
    assertEquals(37, bundle.tweaks.size)
    assertEquals(4, bundle.profiles.size)
    assertEquals(listOf("economia", "equilibrado", "desempenho", "personalizado"), bundle.profiles.map { it.id })
    assertEquals(7, bundle.categories.size)

    // All 7 categories must exist with at least 4 tweaks each
    for (cat in TweakCategory.entries) {
      val count = bundle.tweaks.count { it.category == cat }
      assertTrue("Category ${cat.id} must have >= 4 tweaks, found $count", count >= 4)
    }

    val knownSystemPlaceholders = setOf("pkg", "hz", "w", "h", "layer", "saved", "mapped")
    val placeholderRegex = Regex("\\{([a-zA-Z_]+)\\}")

    for (tweak in bundle.tweaks) {
      assertFalse("Tweak ${tweak.id} must start unvalidated", tweak.validated)
      assertTrue(
        "Tweak ${tweak.id} must have probe, read, reads, or ref",
        tweak.probe.isNotEmpty() || tweak.read != null || tweak.reads.isNotEmpty() || !tweak.ref.isNullOrBlank(),
      )
      assertTrue(
        "Tweak ${tweak.id} must have valid revert mode",
        tweak.revert.mode in setOf("restore_state", "commands", "none"),
      )

      val allCmds = tweak.probe.map { it.argv } +
        tweak.apply.map { it.argv } +
        tweak.revert.commands +
        listOfNotNull(tweak.read?.argv) +
        tweak.reads.map { it.argv }

      for (argv in allCmds) {
        val check = CommandDenylist.validate(argv)
        assertTrue("Denylist rejected catalog cmd in ${tweak.id}: ${check.reason}", check.allowed)
        for (arg in argv) {
          assertFalse("Catalog must never reference su", arg == "su")
          assertFalse("Catalog must never reference magisk", arg.contains("magisk", ignoreCase = true))
        }
      }

      for (ac in tweak.apply) {
        for (arg in ac.argv) {
          for (m in placeholderRegex.findAll(arg)) {
            val key = m.groupValues[1]
            assertTrue(
              "Undefined placeholder {$key} in ${tweak.id}",
              key in knownSystemPlaceholders ||
                tweak.params.containsKey(key) ||
                tweak.computed.containsKey(key),
            )
          }
        }
      }
    }
    assertNotNull(bundle.tweaks.firstOrNull { it.id == "shaders.warmup.measure" })
    assertEquals(600_000L, bundle.tweaks.first { it.id == "cpu.art.compile" }.timeoutMs)
  }
}
