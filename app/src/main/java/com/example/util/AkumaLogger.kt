package com.example.util

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AkumaLogger(context: Context) {
  private val logDir = File(context.filesDir, "logs").apply { mkdirs() }
  private val currentLog = File(logDir, "akuma.log")
  private val backupLog = File(logDir, "akuma.log.1")
  private val lock = Any()
  private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

  fun info(tag: String, msg: String) = write("I", tag, msg)
  fun warn(tag: String, msg: String) = write("W", tag, msg)
  fun error(tag: String, msg: String, tr: Throwable? = null) {
    val full = if (tr != null) "$msg | ${tr.javaClass.simpleName}: ${tr.message}" else msg
    write("E", tag, full)
  }

  fun readRecent(maxChars: Int = 12_000): String = synchronized(lock) {
    if (!currentLog.exists()) return ""
    val text = currentLog.readText()
    return if (text.length <= maxChars) text else text.takeLast(maxChars)
  }

  private fun write(level: String, tag: String, msg: String) = synchronized(lock) {
    rotateIfNeeded()
    val ts = dateFormat.format(Date())
    val sanitized = redact(msg)
    currentLog.appendText("$ts [$level/$tag] $sanitized\n")
  }

  private fun rotateIfNeeded() {
    if (currentLog.exists() && currentLog.length() > MAX_LOG_BYTES) {
      if (backupLog.exists()) backupLog.delete()
      currentLog.renameTo(backupLog)
    }
  }

  private fun redact(input: String): String {
    return input
      .replace(Regex("(token|key|secret|password)=\\S+", RegexOption.IGNORE_CASE), "$1=[REDACTED]")
      .replace(Regex("/data/user/\\d+/"), "/data/user/[UID]/")
  }

  companion object {
    private const val MAX_LOG_BYTES = 256 * 1024L
  }
}
