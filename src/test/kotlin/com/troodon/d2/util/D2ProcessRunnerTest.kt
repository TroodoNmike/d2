package com.troodon.d2.util

import com.intellij.openapi.util.SystemInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.assertFailsWith

class D2ProcessRunnerTest {

    @Before
    fun requireUnixShell() {
        assumeTrue("Uses /bin/sh to stand in for D2", SystemInfo.isUnix)
    }

    private fun sh(script: String) = listOf("/bin/sh", "-c", script)

    @Test
    fun `passes stdin and returns output`() {
        val result = D2ProcessRunner.run(sh("cat"), timeoutSeconds = 10, stdin = "a -> b: zażółć")

        assertEquals(D2ProcessRunner.Result(0, "a -> b: zażółć"), result)
    }

    @Test
    fun `combines stderr with stdout and reports the exit code`() {
        val result = D2ProcessRunner.run(sh("echo out; echo err >&2; exit 3"), timeoutSeconds = 10)

        assertEquals(D2ProcessRunner.Result(3, "out\nerr\n"), result)
    }

    @Test
    fun `does not hang when output exceeds the pipe buffer`() {
        val result = D2ProcessRunner.run(
            sh("head -c 300000 /dev/zero | tr '\\0' x; exit 1"), timeoutSeconds = 10
        )

        assertEquals(1, result.exitCode)
        assertEquals(300_000, result.output.length)
    }

    @Test
    fun `reports the process error when it exits without reading stdin`() {
        val result = D2ProcessRunner.run(
            sh("echo boom; exit 1"), timeoutSeconds = 10, stdin = "x".repeat(1_000_000)
        )

        assertEquals(D2ProcessRunner.Result(1, "boom\n"), result)
    }

    @Test
    fun `kills a stalled process and its children on timeout`() {
        val pidFile = File.createTempFile("d2-runner", ".pid")
        try {
            val ex = assertFailsWith<IOException> {
                D2ProcessRunner.run(sh("sleep 60 & echo \$! > '${pidFile.path}'; wait"), timeoutSeconds = 1)
            }
            assertTrue(ex.message!!.contains("timed out"))

            val child = ProcessHandle.of(pidFile.readText().trim().toLong())
            val deadline = System.nanoTime() + 5_000_000_000L
            while (child.isPresent && child.get().isAlive && System.nanoTime() < deadline) Thread.sleep(20)
            assertTrue("Child process should be killed", child.isEmpty || !child.get().isAlive)
        } finally {
            pidFile.delete()
        }
    }

    @Test
    fun `runs in the given directory`() {
        val dir = Files.createTempDirectory("d2-runner").toRealPath().toFile()
        try {
            val result = D2ProcessRunner.run(sh("pwd -P"), timeoutSeconds = 10, workingDir = dir)

            assertEquals(dir.path, result.output.trim())
        } finally {
            dir.delete()
        }
    }

    @Test
    fun `render timeout stays above the timeout D2 applies itself`() {
        assertEquals(300, D2ProcessRunner.renderTimeoutSeconds("--animate-interval=1000"))
        assertEquals(780, D2ProcessRunner.renderTimeoutSeconds("--sketch --timeout=600"))
        assertEquals(780, D2ProcessRunner.renderTimeoutSeconds("--timeout 600"))
        assertEquals(300, D2ProcessRunner.renderTimeoutSeconds("--timeout=5"))
    }
}
