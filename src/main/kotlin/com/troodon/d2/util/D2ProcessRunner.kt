package com.troodon.d2.util

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Runs a D2 CLI command to completion without risking a deadlock.
 *
 * Output is drained while the process runs. Waiting for exit first would hang as
 * soon as D2 writes more than the OS pipe buffer holds (about 64 KB), because D2
 * blocks on the write and never exits, not even on its own `--timeout`.
 */
object D2ProcessRunner {

    data class Result(val exitCode: Int, val output: String)

    private const val D2_DEFAULT_TIMEOUT_SECONDS = 120L

    // Generous, because D2 may download a browser on the first PNG/PDF/PPTX render.
    private const val TIMEOUT_GRACE_SECONDS = 180L
    private const val STREAM_JOIN_MILLIS = 2_000L

    private val TIMEOUT_ARGUMENT = Regex("""(?:^|\s)--timeout[=\s]+(\d+)""")

    /**
     * Backstop for a render command. Always longer than D2's own timeout (the
     * `--timeout` argument, 120 seconds by default) so D2 gets to report it first.
     */
    fun renderTimeoutSeconds(d2Arguments: String): Long {
        val configured = TIMEOUT_ARGUMENT.find(d2Arguments)?.groupValues?.get(1)?.toLongOrNull()
        return maxOf(configured ?: 0L, D2_DEFAULT_TIMEOUT_SECONDS) + TIMEOUT_GRACE_SECONDS
    }

    /**
     * Runs [command], optionally feeding it [stdin], and returns its exit code and
     * combined stdout/stderr.
     *
     * @throws IOException if the process cannot be started or exceeds [timeoutSeconds].
     */
    fun run(
        command: List<String>,
        timeoutSeconds: Long,
        stdin: String? = null,
        workingDir: File? = null
    ): Result {
        val process = D2ProcessFactory.create(command)
            .redirectErrorStream(true)
            .directory(workingDir)
            .start()

        val output = ByteArrayOutputStream()
        val reader = thread(isDaemon = true, name = "d2-output-reader") {
            try {
                process.inputStream.copyTo(output)
            } catch (_: IOException) {
                // Stream closed because the process was killed.
            }
        }
        val writer = thread(isDaemon = true, name = "d2-input-writer") {
            try {
                process.outputStream.bufferedWriter().use { if (stdin != null) it.write(stdin) }
            } catch (_: IOException) {
                // D2 exited before reading all input; its exit code and output say why.
            }
        }

        try {
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                throw IOException("D2 timed out after ${timeoutSeconds}s")
            }
        } finally {
            if (process.isAlive) {
                // D2 starts a browser for some formats, so stop its children too.
                process.descendants().forEach { it.destroyForcibly() }
                process.destroyForcibly()
            }
        }

        reader.join(STREAM_JOIN_MILLIS)
        writer.join(STREAM_JOIN_MILLIS)
        return Result(process.exitValue(), output.toString(Charsets.UTF_8))
    }
}
