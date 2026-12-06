package com.example.performance

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceEngineTest {

  @Test
  fun parseCpuStatLine_valid() {
    val sample = AkumaPerformanceEngine.parseCpuStatLine(
      "cpu  12345 100 4567 89000 200 10 20 0 0 0",
      "Teste",
    )
    assertNotNull(sample)
    assertEquals(12345L + 100 + 4567 + 10 + 20, sample!!.busyTicks)
    assertEquals(sample.busyTicks + 89000 + 200, sample.totalTicks)
  }

  @Test
  fun parseCpuStatLine_invalidReturnsNull() {
    assertNull(AkumaPerformanceEngine.parseCpuStatLine("intr 1 2 3", "Teste"))
  }

  @Test
  fun readProcMeminfoKotlin_parsesTempFile() {
    val tmp = File.createTempFile("meminfo_test", ".txt")
    try {
      tmp.writeText(
        """
        MemTotal:        8192000 kB
        MemFree:         1024000 kB
        MemAvailable:    4096000 kB
        """.trimIndent()
      )
      val sample = AkumaPerformanceEngine.readProcMeminfoKotlin(tmp)
      assertNotNull(sample)
      assertEquals(8192000L, sample!!.totalKb)
      assertEquals(4096000L, sample.availableKb)
      assertEquals(1024000L, sample.freeKb)
    } finally {
      tmp.delete()
    }
  }

  @Test
  fun runDiagnostics_returnsHonestKotlinFallbackOnJvm() {
    val diag = AkumaPerformanceEngine.runDiagnostics(10_000)
    assertTrue(diag.kotlinDurationNs > 0)
    assertTrue(diag.activeBackend.contains("Kotlin"))
  }
}
