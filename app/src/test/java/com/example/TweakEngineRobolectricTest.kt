package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.catalog.CatalogRepository
import com.example.data.AkumaDatabase
import com.example.engine.CommandMerger
import com.example.engine.DisplayModeInfo
import com.example.engine.ParameterValidationException
import com.example.engine.ParameterValidator
import com.example.engine.TweakEngine
import com.example.engine.TweakOutcome
import com.example.shaders.ShaderWarmupCoordinator
import com.example.shizuku.CommandDenylist
import com.example.shizuku.ShellExecResult
import com.example.shizuku.ShellExecutor
import com.example.telemetry.TelemetryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TweakEngineRobolectricTest {

  private lateinit var db: AkumaDatabase
  private lateinit var engineScope: CoroutineScope

  private class FakeShellExecutor(
    var available: Boolean = true,
    val handler: (List<String>) -> ShellExecResult,
  ) : ShellExecutor {
    val history = mutableListOf<List<String>>()
    val timeouts = mutableListOf<Long>()
    override fun isAvailable(): Boolean = available
    override suspend fun exec(argv: List<String>, timeoutMs: Long): ShellExecResult {
      history.add(argv)
      timeouts.add(timeoutMs)
      return handler(argv)
    }
  }

  @Before
  fun setUp() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(ctx, AkumaDatabase::class.java).allowMainThreadQueries().build()
    engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
  }

  @After
  fun tearDown() {
    db.close()
  }

  private fun buildEngine(shell: ShellExecutor, sdk: Int = 34): TweakEngine {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    val catalog = CatalogRepository(ctx).loadCatalog()
    val validator = ParameterValidator(
      packageExists = { it == "com.dts.freefireth" || it == "com.example.game" },
      supportedModesProvider = { listOf(DisplayModeInfo(1080, 2400, 60), DisplayModeInfo(1080, 2400, 120)) },
      surfaceFlingerLayersProvider = { listOf("SurfaceView[com.dts.freefireth/com.dts.freefireth.FFMainActivity]#0") },
    )
    return TweakEngine(
      catalog = catalog,
      shell = shell,
      validator = validator,
      dao = db.dao(),
      scope = engineScope,
      sdkIntProvider = { sdk },
      oemProvider = { "google" },
    )
  }

  @Test
  fun applyAndRevertFlow_withReadBackVerification() = runBlocking {
    var animScale = "1.0"
    val shell = FakeShellExecutor { argv ->
      when {
        argv == listOf("settings", "get", "global", "window_animation_scale") ->
          ShellExecResult(0, "$animScale\n", "", false, 2)
        argv.take(4) == listOf("settings", "put", "global", "window_animation_scale") -> {
          animScale = argv[4]
          ShellExecResult(0, "", "", false, 3)
        }
        else -> ShellExecResult(0, "", "", false, 1)
      }
    }

    val engine = buildEngine(shell)
    val applyRes = engine.applyTweak("touch.anim.window", null, mapOf("s" to "0.5"))
    assertEquals(TweakOutcome.APPLIED, applyRes.outcome)
    assertEquals("0.5", animScale)

    val audit = db.dao().getRecentAudit(10)
    assertTrue(audit.any { it.tweakId == "touch.anim.window" && it.outcome == "applied" })

    val revRes = engine.revertTweak("touch.anim.window", null)
    assertEquals(TweakOutcome.APPLIED, revRes.outcome)
    assertEquals("1.0", animScale)
  }

  @Test
  fun readBackDetectsSystemRevert() = runBlocking {
    val shell = FakeShellExecutor { argv ->
      when {
        argv == listOf("settings", "get", "global", "disable_window_blurs") ->
          ShellExecResult(0, "0\n", "", false, 2) // OEM forced back to 0!
        else -> ShellExecResult(0, "", "", false, 2)
      }
    }
    val engine = buildEngine(shell)
    val res = engine.applyTweak("gpu.ui.disable_blur", null)
    assertEquals(TweakOutcome.REVERTED_BY_SYSTEM, res.outcome)
  }

  @Test
  fun appendCsv_and_refuseExistingAngle_behaveCorrectly() = runBlocking {
    var optInCsv = "com.other.game"
    val shell = FakeShellExecutor { argv ->
      when {
        argv == listOf("settings", "get", "global", "updatable_driver_production_opt_in_apps") ->
          ShellExecResult(0, "$optInCsv\n", "", false, 2)
        argv.take(4) == listOf("settings", "put", "global", "updatable_driver_production_opt_in_apps") -> {
          optInCsv = argv[4]
          ShellExecResult(0, "", "", false, 2)
        }
        argv == listOf("settings", "get", "global", "angle_gl_driver_selection_pkgs") ->
          ShellExecResult(0, "com.existing.app\n", "", false, 2)
        argv == listOf("settings", "get", "global", "angle_gl_driver_selection_values") ->
          ShellExecResult(0, "angle\n", "", false, 2)
        else -> ShellExecResult(0, "", "", false, 1)
      }
    }
    val engine = buildEngine(shell)

    val optRes = engine.applyTweak("gpu.driver.updatable_optin", "com.dts.freefireth")
    assertEquals(TweakOutcome.APPLIED, optRes.outcome)
    assertEquals("com.other.game,com.dts.freefireth", optInCsv)

    val angleRes = engine.applyTweak("engine.angle.per_app", "com.dts.freefireth")
    assertEquals(TweakOutcome.FAILED, angleRes.outcome)
    assertTrue(angleRes.message.contains("com.existing.app"))
  }

  @Test
  fun computedResolutionScale_usesEvenDimensions() = runBlocking {
    var wmSize = "Physical size: 1080x2400"
    val shell = FakeShellExecutor { argv ->
      when {
        argv == listOf("wm", "size") -> ShellExecResult(0, "$wmSize\n", "", false, 2)
        argv.take(2) == listOf("wm", "size") && argv.size == 3 -> {
          wmSize = "Physical size: 1080x2400\nOverride size: ${argv[2]}"
          ShellExecResult(0, "", "", false, 2)
        }
        else -> ShellExecResult(0, "", "", false, 1)
      }
    }
    val engine = buildEngine(shell)
    val res = engine.applyTweak("gpu.display.resolution", null, mapOf("resolutionScale" to "0.8"))
    assertEquals(TweakOutcome.APPLIED, res.outcome)
    assertEquals("864x1920", res.afterValue)
    assertTrue(res.pendingDisplayConfirm)
    engine.confirmDisplayTweak("gpu.display.resolution", null)
  }

  @Test
  fun commandDenylistBlocksDangerousAndRootCommands() {
    assertFalse(CommandDenylist.validate(listOf("su", "-c", "id")).allowed)
    assertFalse(CommandDenylist.validate(listOf("sh", "-c", "echo hi")).allowed)
    assertFalse(CommandDenylist.validate(listOf("pm", "clear", "com.dts.freefireth")).allowed)
    assertFalse(CommandDenylist.validate(listOf("pm", "trim-caches", "1G")).allowed)
    assertFalse(CommandDenylist.validate(listOf("setprop", "ro.build.tags", "test")).allowed)
    assertFalse(CommandDenylist.validate(listOf("settings", "put", "secure", "enabled_notification_listeners", "x")).allowed)
    assertFalse(CommandDenylist.validate(listOf("cat", "/sys/class/thermal/thermal_zone0/temp")).allowed)
    assertTrue(CommandDenylist.validate(listOf("df", "/data")).allowed)
  }

  @Test(expected = ParameterValidationException::class)
  fun parameterValidatorRejectsUnknownPackage() {
    val validator = ParameterValidator(
      packageExists = { false },
      supportedModesProvider = { emptyList() },
    )
    validator.validatePackageName("com.fake.missing")
  }

  @Test(expected = ParameterValidationException::class)
  fun parameterValidatorRejectsUnsupportedRefreshRate() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    val catalog = CatalogRepository(ctx).loadCatalog()
    val tweak = catalog.tweaks.first { it.id == "fps.refresh.peak_aosp" }
    val validator = ParameterValidator(
      packageExists = { true },
      supportedModesProvider = { listOf(DisplayModeInfo(1080, 2400, 60)) },
    )
    validator.validateAndResolve(tweak, null, mapOf("hz" to "144"))
  }

  @Test
  fun commandMergerResolvesConflictsAndFusesGameSet() {
    val res = CommandMerger.resolveConflicts(
      listOf("fps.refresh.peak_aosp", "fps.refresh.xiaomi_user_rate", "stable.refresh.lock")
    )
    assertEquals(listOf("stable.refresh.lock"), res.keptIds)
    assertTrue(res.droppedWithReason.containsKey("fps.refresh.peak_aosp"))
    assertTrue(res.droppedWithReason.containsKey("fps.refresh.xiaomi_user_rate"))

    val merged = CommandMerger.mergeCommands(
      listOf(
        listOf("cmd", "game", "mode", "performance", "com.dts.freefireth"),
        listOf("cmd", "game", "set", "--mode", "performance", "--downscale", "0.8", "com.dts.freefireth"),
        listOf("cmd", "game", "set", "--mode", "performance", "--fps", "60", "com.dts.freefireth"),
      )
    )
    assertEquals(1, merged.size)
    assertTrue(merged[0].contains("--downscale"))
    assertTrue(merged[0].contains("--fps"))
  }

  @Test
  fun latencyParsersComputeFpsAndP95() {
    val sampleLatency = """
      16666666
      1000000000 1016666666 1017000000
      1016666666 1033333332 1034000000
      1033333332 1050000000 1051000000
      1050000000 1066666666 1067000000
      1066666666 1083333332 1084000000
    """.trimIndent()
    val fps = TelemetryRepository.computeFpsFromLatency(sampleLatency)
    assertNotNull(fps)
    assertEquals(60.0, fps!!, 2.0)

    val p95 = ShaderWarmupCoordinator.parseP95AndJank(sampleLatency)
    assertNotNull(p95)
    assertTrue(p95!!.first in 15.0..18.0)
  }
}
