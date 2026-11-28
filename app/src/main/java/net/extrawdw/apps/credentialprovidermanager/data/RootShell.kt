package net.extrawdw.apps.credentialprovidermanager.data

import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Minimal `su -c` runner for rooted devices (Magisk, KernelSU, ...).
 *
 * stdout and stderr are merged. A Magisk "grant access" prompt blocks the first call until the user
 * answers it, so the timeout is generous.
 */
internal object RootShell {
    private const val TIMEOUT_SECONDS = 20L

    class Result(val exitCode: Int, val output: String) {
        val ok get() = exitCode == 0
    }

    /** @throws IOException if `su` is missing, times out or cannot be run. */
    fun run(script: String): Result {
        val process = ProcessBuilder("su", "-c", script).redirectErrorStream(true).start()
        try {
            process.outputStream.close()
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw IOException("su timed out")
            val output = process.inputStream.bufferedReader().use { it.readText() }
            return Result(process.exitValue(), output)
        } finally {
            process.destroy()
        }
    }

    /** True when `su` exists, was granted, and really runs as uid 0. */
    fun isAvailable(): Boolean = try {
        val result = run("id -u")
        result.ok && result.output.trim().lineSequence().lastOrNull()?.trim() == "0"
    } catch (_: IOException) {
        false
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }
}
