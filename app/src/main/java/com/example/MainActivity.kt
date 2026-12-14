package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.bridge.BridgeController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : ComponentActivity() {

  private lateinit var bridge: BridgeController
  private var webViewRef: WebView? = null
  private var jsReplyProxy: JavaScriptReplyProxy? = null
  private var pendingExternalUrl by mutableStateOf<String?>(null)
  private var webViewReloadTick by mutableStateOf(0)

  private val requestNotificationPerm =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

  override fun onCreate(savedInstanceState: Bundle?) {
    installSplashScreen()
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
    )

    val app = application as AkumaApplication
    val catalog = app.catalogRepo.loadCatalog()
    bridge = BridgeController(
      context = this,
      catalog = catalog,
      preferences = app.preferences,
      shizuku = app.shizukuManager,
      telemetry = app.telemetryRepo,
      gameDetector = app.gameDetector,
      tweakEngine = app.tweakEngine,
      shaderCoordinator = app.shaderCoordinator,
      dao = app.database.dao(),
      logger = app.logger,
      crashHandler = app.crashHandler,
      scope = lifecycleScope,
      onRequestPostNotifications = { maybeRequestNotificationPermission() },
    )

    bridge.attachEmitter { event, data ->
      val envelope = JSONObject().put("event", event).put("data", data).toString()
      runOnUiThread {
        jsReplyProxy?.postMessage(envelope)
      }
    }

    // Observe Shizuku state changes and forward to UI
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        app.shizukuManager.state.collectLatest { snap ->
          bridge.pushEvent(
            "shizuku.changed",
            JSONObject().put("status", snap.status.wireValue).put("bound", snap.serviceBound),
          )
        }
      }
    }

    // Adaptive telemetry ticker: paused when backgrounded unless session active, slower on Home, faster on Monitor
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        while (true) {
          val screen = bridge.currentScreen
          val intervalMs = when (screen) {
            "monitor" -> 1200L
            "home" -> 3000L
            else -> 5000L
          }
          if (screen == "monitor" || screen == "home") {
            val prefs = app.preferences.getCurrent()
            val snap = app.telemetryRepo.captureSnapshot(
              includeFpsViaShizuku = screen == "monitor",
              activePkg = prefs.activeGamePkg,
            )
            val data = JSONObject()
              .put("ramUsedMb", snap.ramUsedMb)
              .put("ramTotalMb", snap.ramTotalMb)
              .put("ramPercent", snap.ramPercent)
              .put("ramSource", snap.ramSource)
              .put("cpuValue", snap.cpuPercent.value)
              .put("cpuNum", snap.cpuPercent.numeric ?: JSONObject.NULL)
              .put("cpuSource", snap.cpuPercent.source)
              .put("tempValue", snap.temperatureC.value)
              .put("tempNum", snap.temperatureC.numeric ?: JSONObject.NULL)
              .put("tempSource", snap.temperatureC.source)
              .put("fpsValue", snap.fps.value)
              .put("fpsNum", snap.fps.numeric ?: JSONObject.NULL)
              .put("fpsSource", snap.fps.source)
              .put("batteryPercent", snap.batteryPercent)
              .put("batteryRemaining", snap.batteryRemaining.value)
              .put("batterySource", snap.batteryRemaining.source)
              .put("appRamMb", String.format("%.1f", snap.appRamMb))
              .put("appCpuMs", snap.appCpuMs)
            bridge.pushEvent("telemetry.tick", data)
          }
          delay(intervalMs)
        }
      }
    }

    setContent {
      BackHandler {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
          wv.goBack()
        } else {
          finish()
        }
      }

      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.Black)
      ) {
        val tick = webViewReloadTick
        var lastHandledTick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
        AndroidView(
          modifier = Modifier
            .fillMaxSize()
            .testTag("akuma_webview"),
          factory = { ctx -> createHardenedWebView(ctx) },
          update = { wv ->
            if (tick > 0 && tick != lastHandledTick) {
              lastHandledTick = tick
              wv.loadUrl(UI_ENTRY_URL)
            }
          },
        )

        val pendingUrl = pendingExternalUrl
        if (pendingUrl != null) {
          AlertDialog(
            onDismissRequest = { pendingExternalUrl = null },
            title = { Text("Abrir link externo?") },
            text = { Text(pendingUrl) },
            confirmButton = {
              TextButton(onClick = {
                pendingExternalUrl = null
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pendingUrl))) }
              }) { Text("Abrir") }
            },
            dismissButton = {
              TextButton(onClick = { pendingExternalUrl = null }) { Text("Cancelar") }
            },
          )
        }
      }
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  private fun createHardenedWebView(ctx: android.content.Context): WebView {
    WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
    val assetLoader = WebViewAssetLoader.Builder()
      .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx))
      .build()

    return WebView(ctx).apply {
      setBackgroundColor(AndroidColor.BLACK)
      settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = false
        allowFileAccess = false
        allowContentAccess = false
        @Suppress("DEPRECATION")
        allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        allowUniversalAccessFromFileURLs = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        cacheMode = WebSettings.LOAD_NO_CACHE
      }

      webViewClient = object : WebViewClientCompat() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
          return assetLoader.shouldInterceptRequest(request.url)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
          val url = request.url.toString()
          if (url.startsWith(APP_ORIGIN)) return false
          pendingExternalUrl = url
          return true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
          (application as AkumaApplication).logger.error("WebView", "Render process gone didCrash=${detail.didCrash()}")
          jsReplyProxy = null
          webViewReloadTick++
          return true
        }
      }

      if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
        WebViewCompat.addWebMessageListener(
          this,
          "akumaNative",
          setOf(APP_ORIGIN),
        ) { _, message, sourceOrigin, isMainFrame, replyProxy ->
          if (!isMainFrame || sourceOrigin.toString() != APP_ORIGIN) return@addWebMessageListener
          jsReplyProxy = replyProxy
          val text = message.data ?: return@addWebMessageListener
          bridge.handleMessage(text) { responseJson ->
            runOnUiThread { replyProxy.postMessage(responseJson) }
          }
        }
      }

      webViewRef = this
      loadUrl(UI_ENTRY_URL)
    }
  }

  private fun maybeRequestNotificationPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
        != PackageManager.PERMISSION_GRANTED
      ) {
        requestNotificationPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  companion object {
    const val APP_ORIGIN = "https://appassets.androidplatform.net"
    const val UI_ENTRY_URL = "$APP_ORIGIN/assets/ui/index.html"
  }
}
