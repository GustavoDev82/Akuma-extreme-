package com.example

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.StrictMode
import com.example.catalog.CatalogRepository
import com.example.data.AkumaDatabase
import com.example.data.PreferencesRepository
import com.example.engine.ParameterValidator
import com.example.engine.TweakEngine
import com.example.shaders.ShaderWarmupCoordinator
import com.example.shizuku.ShizukuManager
import com.example.telemetry.GameDetector
import com.example.telemetry.TelemetryRepository
import com.example.util.AkumaLogger
import com.example.util.CrashHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AkumaApplication : Application() {

  val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  lateinit var logger: AkumaLogger
    private set
  lateinit var crashHandler: CrashHandler
    private set
  lateinit var database: AkumaDatabase
    private set
  lateinit var preferences: PreferencesRepository
    private set
  lateinit var catalogRepo: CatalogRepository
    private set
  lateinit var shizukuManager: ShizukuManager
    private set
  lateinit var telemetryRepo: TelemetryRepository
    private set
  lateinit var gameDetector: GameDetector
    private set
  lateinit var tweakEngine: TweakEngine
    private set
  lateinit var shaderCoordinator: ShaderWarmupCoordinator
    private set

  override fun onCreate() {
    super.onCreate()
    if (BuildConfig.DEBUG) {
      StrictMode.setThreadPolicy(
        StrictMode.ThreadPolicy.Builder()
          .detectNetwork()
          .penaltyLog()
          .build()
      )
      StrictMode.setVmPolicy(
        StrictMode.VmPolicy.Builder()
          .detectLeakedClosableObjects()
          .penaltyLog()
          .build()
      )
    }

    logger = AkumaLogger(this)
    crashHandler = CrashHandler(this, logger).also { it.install() }
    database = AkumaDatabase.get(this)
    preferences = PreferencesRepository(this)
    catalogRepo = CatalogRepository(this)
    shizukuManager = ShizukuManager(this).also { it.registerListeners() }
    telemetryRepo = TelemetryRepository(this, shizukuManager)
    gameDetector = GameDetector(this)

    val catalog = catalogRepo.loadCatalog()
    val validator = ParameterValidator(
      packageExists = { pkg ->
        runCatching {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
          } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(pkg, 0)
          }
          true
        }.getOrDefault(false)
      },
      supportedModesProvider = { telemetryRepo.getSupportedDisplayModes() },
    )

    tweakEngine = TweakEngine(
      catalog = catalog,
      shell = shizukuManager,
      validator = validator,
      dao = database.dao(),
      scope = appScope,
    )
    shaderCoordinator = ShaderWarmupCoordinator(
      shell = shizukuManager,
      telemetry = telemetryRepo,
      engine = tweakEngine,
      dao = database.dao(),
    )

    // Session watchdog: if a previous session crashed before reverting, revert once Shizuku service binds
    appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
      val pendingWatchdog = preferences.getCurrent().activeSessionWatchdogPkg
      if (pendingWatchdog.isNotBlank()) {
        logger.warn(
          "Watchdog",
          "Sessão anterior não encerrada para $pendingWatchdog; aguardando Shizuku ativo para reverter.",
        )
        shizukuManager.state.collect { snap ->
          if (snap.status == com.example.shizuku.ShizukuStatus.GRANTED && snap.serviceBound) {
            tweakEngine.revertAll(sessionOnly = true)
            preferences.setWatchdogSessionPkg("")
            logger.info("Watchdog", "Ajustes de sessão revertidos com sucesso.")
            throw kotlinx.coroutines.CancellationException("Watchdog concluído")
          }
        }
      }
    }
  }
}
