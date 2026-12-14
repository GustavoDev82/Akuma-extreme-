package com.example.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import rikka.shizuku.Shizuku

enum class ShizukuStatus(val wireValue: String) {
  NOT_INSTALLED("not_installed"),
  NOT_STARTED("not_started"),
  PERMISSION_PENDING("permission_pending"),
  GRANTED("granted"),
  INCOMPATIBLE_VERSION("incompatible_version"),
}

data class ShizukuSnapshot(
  val status: ShizukuStatus,
  val serviceBound: Boolean,
  val shellUid: Int? = null,
  val apiVersion: Int? = null,
)

class ShizukuManager(private val context: Context) : ShellExecutor {

  private val _state = MutableStateFlow(ShizukuSnapshot(ShizukuStatus.NOT_STARTED, false))
  val state: StateFlow<ShizukuSnapshot> = _state.asStateFlow()

  @Volatile private var remoteService: IShizukuShellService? = null

  private val userServiceArgs by lazy {
    Shizuku.UserServiceArgs(ComponentName(context.packageName, ShizukuShellService::class.java.name))
      .daemon(false)
      .processNameSuffix("akuma_shell")
      .debuggable(BuildConfig.DEBUG)
      .version(BuildConfig.VERSION_CODE)
  }

  private val bindingInProgress = java.util.concurrent.atomic.AtomicBoolean(false)
  @Volatile private var cachedShellUid: Int? = null

  private val serviceConnection = object : ServiceConnection {
    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
      val stub = IShizukuShellService.Stub.asInterface(service)
      remoteService = stub
      bindingInProgress.set(false)
      val uid = runCatching { stub?.getUid() }.getOrNull()
      cachedShellUid = uid
      _state.value = _state.value.copy(
        status = ShizukuStatus.GRANTED,
        serviceBound = stub != null,
        shellUid = uid,
      )
    }

    override fun onServiceDisconnected(name: ComponentName?) {
      remoteService = null
      cachedShellUid = null
      bindingInProgress.set(false)
      refreshStatus()
    }
  }

  private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
    refreshStatus()
  }

  private val binderDeadListener = Shizuku.OnBinderDeadListener {
    remoteService = null
    cachedShellUid = null
    bindingInProgress.set(false)
    refreshStatus()
  }

  private val permissionResultListener =
    Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
      if (requestCode == REQUEST_CODE_SHIZUKU) {
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
          refreshStatus()
        } else {
          _state.value = _state.value.copy(
            status = ShizukuStatus.PERMISSION_PENDING,
            serviceBound = false,
          )
        }
      }
    }

  fun registerListeners() {
    runCatching {
      Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
      Shizuku.addBinderDeadListener(binderDeadListener)
      Shizuku.addRequestPermissionResultListener(permissionResultListener)
    }
    refreshStatus()
  }

  fun unregisterListeners() {
    runCatching {
      Shizuku.removeBinderReceivedListener(binderReceivedListener)
      Shizuku.removeBinderDeadListener(binderDeadListener)
      Shizuku.removeRequestPermissionResultListener(permissionResultListener)
      if (remoteService != null) {
        Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
      }
    }
    remoteService = null
    cachedShellUid = null
    bindingInProgress.set(false)
  }

  fun refreshStatus(): ShizukuSnapshot {
    val installed = isShizukuAppInstalled()
    val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    val snapshot = when {
      !binderAlive && !installed -> ShizukuSnapshot(ShizukuStatus.NOT_INSTALLED, false)
      !binderAlive -> ShizukuSnapshot(ShizukuStatus.NOT_STARTED, false)
      runCatching { Shizuku.isPreV11() }.getOrDefault(true) -> {
        ShizukuSnapshot(ShizukuStatus.INCOMPATIBLE_VERSION, false)
      }
      runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }
        .getOrDefault(false) -> {
        ensureBound()
        ShizukuSnapshot(
          status = ShizukuStatus.GRANTED,
          serviceBound = remoteService != null,
          shellUid = cachedShellUid,
          apiVersion = runCatching { Shizuku.getVersion() }.getOrNull(),
        )
      }
      else -> ShizukuSnapshot(
        status = ShizukuStatus.PERMISSION_PENDING,
        serviceBound = false,
        apiVersion = runCatching { Shizuku.getVersion() }.getOrNull(),
      )
    }
    _state.value = snapshot
    return snapshot
  }

  fun requestPermission() {
    val current = refreshStatus()
    if (current.status == ShizukuStatus.PERMISSION_PENDING) {
      runCatching { Shizuku.requestPermission(REQUEST_CODE_SHIZUKU) }
    }
  }

  private fun ensureBound() {
    if (remoteService != null || !bindingInProgress.compareAndSet(false, true)) return
    runCatching {
      Shizuku.bindUserService(userServiceArgs, serviceConnection)
    }.onFailure {
      bindingInProgress.set(false)
    }
  }

  private fun isShizukuAppInstalled(): Boolean {
    return runCatching {
      context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
      true
    }.getOrDefault(false)
  }

  override fun isAvailable(): Boolean {
    val snap = _state.value
    return snap.status == ShizukuStatus.GRANTED && remoteService != null
  }

  override suspend fun exec(argv: List<String>, timeoutMs: Long): ShellExecResult =
    withContext(Dispatchers.IO) {
      val check = CommandDenylist.validate(argv)
      if (!check.allowed) {
        return@withContext ShellExecResult(
          exitCode = -403,
          stdout = "",
          stderr = "BLOCKED_BY_DENYLIST: ${check.reason}",
          timedOut = false,
          durationMs = 0L,
        )
      }
      val svc = remoteService
      if (svc == null) {
        ensureBound()
        return@withContext ShellExecResult(
          exitCode = -503,
          stdout = "",
          stderr = "Shizuku UserService indisponível",
          timedOut = false,
          durationMs = 0L,
        )
      }
      try {
        val raw = svc.exec(argv.toTypedArray(), timeoutMs.toInt().coerceIn(200, 600_000))
        val json = JSONObject(raw)
        ShellExecResult(
          exitCode = json.optInt("exitCode", -1),
          stdout = json.optString("stdout", ""),
          stderr = json.optString("stderr", ""),
          timedOut = json.optBoolean("timedOut", false),
          durationMs = json.optLong("durationMs", 0L),
        )
      } catch (e: Exception) {
        remoteService = null
        refreshStatus()
        ShellExecResult(
          exitCode = -500,
          stdout = "",
          stderr = e.message ?: "Falha na chamada Shizuku AIDL",
          timedOut = false,
          durationMs = 0L,
        )
      }
    }

  companion object {
    private const val REQUEST_CODE_SHIZUKU = 4102
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
  }
}
