package com.example.util

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CrashHandler(
  private val context: Context,
  private val logger: AkumaLogger,
) : Thread.UncaughtExceptionHandler {

  private val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
  private val crashFile = File(context.filesDir, "last_crash_report.txt")

  fun install() {
    Thread.setDefaultUncaughtExceptionHandler(this)
  }

  fun readLastCrashReport(): String? {
    return if (crashFile.exists()) crashFile.readText().takeIf { it.isNotBlank() } else null
  }

  fun clearCrashReport() {
    if (crashFile.exists()) crashFile.delete()
  }

  override fun uncaughtException(thread: Thread, throwable: Throwable) {
    runCatching {
      val sw = StringWriter()
      throwable.printStackTrace(PrintWriter(sw))
      val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
      val report = buildString {
        appendLine("=== AKUMA CRASH REPORT ===")
        appendLine("Time: $ts")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("Thread: ${thread.name}")
        appendLine(sw.toString())
      }
      crashFile.writeText(report)
      logger.error("CrashHandler", "Uncaught exception on ${thread.name}", throwable)
    }
    defaultHandler?.uncaughtException(thread, throwable)
  }
}
