package com.example.shizuku

data class ShellExecResult(
  val exitCode: Int,
  val stdout: String,
  val stderr: String,
  val timedOut: Boolean,
  val durationMs: Long,
) {
  val isSuccess: Boolean get() = exitCode == 0 && !timedOut
}

interface ShellExecutor {
  fun isAvailable(): Boolean
  suspend fun exec(argv: List<String>, timeoutMs: Long = 5000L): ShellExecResult
}
