package com.example.shizuku

import android.os.Process
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import org.json.JSONObject

/**
 * Runs inside the privileged Shizuku `shell` process (UID 2000, non-root).
 * Uses ProcessBuilder with fixed argv only — never `sh -c`, never pipes.
 */
class ShizukuShellService : IShizukuShellService.Stub() {

  override fun exec(argv: Array<out String>?, timeoutMs: Int): String {
    val args = argv?.toList().orEmpty()
    val check = CommandDenylist.validate(args)
    if (!check.allowed) {
      return encodeResult(
        exitCode = -403,
        stdout = "",
        stderr = "BLOCKED_BY_DENYLIST: ${check.reason}",
        timedOut = false,
        durationMs = 0L,
      )
    }

    val safeTimeout = timeoutMs.coerceIn(200, MAX_TIMEOUT_MS)
    val startedAt = System.currentTimeMillis()
    var process: java.lang.Process? = null
    return try {
      process = ProcessBuilder(args).start()
      val outStream = ByteArrayOutputStream()
      val errStream = ByteArrayOutputStream()

      val tOut = Thread { drainCapped(process.inputStream, outStream) }
      val tErr = Thread { drainCapped(process.errorStream, errStream) }
      tOut.start()
      tErr.start()

      val finished = process.waitFor(safeTimeout.toLong(), TimeUnit.MILLISECONDS)
      if (!finished) {
        process.destroyForcibly()
      }
      tOut.join(500)
      tErr.join(500)

      val duration = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
      val exitCode = if (finished) process.exitValue() else -124
      encodeResult(
        exitCode = exitCode,
        stdout = outStream.toString(Charsets.UTF_8.name()),
        stderr = errStream.toString(Charsets.UTF_8.name()),
        timedOut = !finished,
        durationMs = duration,
      )
    } catch (e: Exception) {
      val duration = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
      encodeResult(
        exitCode = -1,
        stdout = "",
        stderr = e.message ?: "Execution failed",
        timedOut = false,
        durationMs = duration,
      )
    } finally {
      process?.destroy()
    }
  }

  override fun getUid(): Int = Process.myUid()

  override fun destroy() {
    exitProcess(0)
  }

  private fun drainCapped(input: InputStream, output: ByteArrayOutputStream) {
    val buf = ByteArray(4096)
    var total = 0
    try {
      while (true) {
        val read = input.read(buf)
        if (read <= 0) break
        if (total < MAX_OUTPUT_BYTES) {
          val toWrite = minOf(read, MAX_OUTPUT_BYTES - total)
          output.write(buf, 0, toWrite)
          total += toWrite
        }
      }
    } catch (_: Exception) {
      // Stream closed when process exits or times out
    }
  }

  private fun encodeResult(
    exitCode: Int,
    stdout: String,
    stderr: String,
    timedOut: Boolean,
    durationMs: Long,
  ): String {
    return JSONObject()
      .put("exitCode", exitCode)
      .put("stdout", stdout)
      .put("stderr", stderr)
      .put("timedOut", timedOut)
      .put("durationMs", durationMs)
      .toString()
  }

  companion object {
    private const val MAX_TIMEOUT_MS = 600_000
    private const val MAX_OUTPUT_BYTES = 65536
  }
}
