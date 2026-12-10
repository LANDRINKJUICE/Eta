package io.github.mangi.eta.agent.site

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 外部执行器：分类、截断与超时预算都用假执行器钉住，不碰 Android / Linux 环境。 */
class SiteExternalRunnerTest {

    private class FakeExecutor(private val behavior: (String, Long) -> RawExec) : ExternalCommandExecutor {
        val received = mutableListOf<Pair<String, Long>>()

        override fun exec(command: String, timeoutMs: Long): RawExec {
            received += command to timeoutMs
            return behavior(command, timeoutMs)
        }
    }

    private fun succeeding(stdout: String = "", stderr: String = ""): FakeExecutor =
        FakeExecutor { _, _ -> RawExec(exitCode = 0, stdout = stdout, stderr = stderr, timedOut = false, durationMs = 7L) }

    @Test
    fun `exit 0 keeps stdout verbatim and leaves failure code empty`() {
        val stdout = "{\"id\":\"abc\",\"title\":\"中文标题\"}\n"
        val command = "yt-dlp -J --no-playlist \"https://example.com/v\""
        val executor = succeeding(stdout)

        val result = SiteExternalRunner.runWith(executor, command, 5_000L)

        assertTrue(result.ok)
        assertEquals("", result.failureCode)
        assertEquals("", result.failureMessage)
        assertEquals(stdout, result.stdout)
        assertEquals(0, result.exitCode)
        assertFalse(result.timedOut)
        assertEquals(7L, result.durationMs)
        // 回显给模型的是实际执行的那条命令，未被改写
        assertEquals(command, result.command)
        assertEquals(command, executor.received.single().first)
    }

    @Test
    fun `non-zero exit reports failed with exit code and stderr fragment`() {
        val executor = FakeExecutor { _, _ ->
            RawExec(exitCode = 2, stdout = "", stderr = "ERROR: Unsupported URL: x", timedOut = false, durationMs = 11L)
        }

        val result = SiteExternalRunner.runWith(executor, "yt-dlp -J x", 1_000L)

        assertFalse(result.ok)
        assertEquals("SITE_EXTERNAL_FAILED", result.failureCode)
        assertEquals(2, result.exitCode)
        assertEquals("ERROR: Unsupported URL: x", result.stderr)
        assertTrue(result.failureMessage.contains("exit=2"))
        assertTrue(result.failureMessage.contains("ERROR: Unsupported URL: x"))
    }

    @Test
    fun `exit 127 reports not found with the missing command name`() {
        val executor = FakeExecutor { _, _ ->
            RawExec(exitCode = 127, stdout = "", stderr = "sh: 1: yt-dlp: not found", timedOut = false, durationMs = 3L)
        }

        val result = SiteExternalRunner.runWith(executor, "yt-dlp -J x", 1_000L)

        assertEquals("SITE_EXTERNAL_NOT_FOUND", result.failureCode)
        assertTrue(result.failureMessage.contains("「yt-dlp」"))
        assertTrue(result.failureMessage.contains("sh: 1: yt-dlp: not found"))
    }

    @Test
    fun `pipeline names the command that is actually missing`() {
        val executor = FakeExecutor { _, _ ->
            RawExec(exitCode = 127, stdout = "", stderr = "sh: jq: not found", timedOut = false, durationMs = 3L)
        }

        val result = SiteExternalRunner.runWith(executor, "curl -s https://example.com | jq .", 1_000L)

        assertEquals("SITE_EXTERNAL_NOT_FOUND", result.failureCode)
        // 缺的是管道第二个命令，报「curl」会把人带偏
        assertTrue(result.failureMessage.contains("「jq」"))
    }

    @Test
    fun `stderr mentioning not found without 127 is still not found`() {
        val executor = FakeExecutor { _, _ ->
            RawExec(exitCode = 1, stdout = "", stderr = "ERROR: config file not found: /root/.config/x", timedOut = false, durationMs = 3L)
        }

        val result = SiteExternalRunner.runWith(executor, "rsshub start", 1_000L)

        assertEquals("SITE_EXTERNAL_NOT_FOUND", result.failureCode)
    }

    @Test
    fun `exit 0 wins over a not found warning on stderr`() {
        val executor = succeeding(stdout = "{\"ok\":true}", stderr = "warning: optional plugin not found")

        val result = SiteExternalRunner.runWith(executor, "rsshub route /x", 1_000L)

        assertTrue(result.ok)
        assertEquals("", result.failureCode)
        assertEquals("warning: optional plugin not found", result.stderr)
    }

    @Test
    fun `timeout reports the budget and the command`() {
        val executor = FakeExecutor { _, _ ->
            RawExec(exitCode = -2, stdout = "", stderr = "", timedOut = true, durationMs = 5_000L)
        }
        val command = "yt-dlp -J \"https://example.com/v\""

        val result = SiteExternalRunner.runWith(executor, command, 5_000L)

        assertFalse(result.ok)
        assertTrue(result.timedOut)
        assertEquals("SITE_EXTERNAL_TIMEOUT", result.failureCode)
        assertTrue(result.failureMessage.contains("超过 5000 ms"))
        assertTrue(result.failureMessage.contains(command))
    }

    @Test
    fun `blank command never reaches the executor`() {
        for (command in listOf("", "   ", "\n\t ")) {
            val executor = succeeding()

            val result = SiteExternalRunner.runWith(executor, command, 1_000L)

            assertFalse(result.ok)
            assertEquals("SITE_EXTERNAL_EMPTY_COMMAND", result.failureCode)
            assertEquals("", result.stdout)
            assertEquals(-1, result.exitCode)
            assertTrue(executor.received.isEmpty())
        }
    }

    @Test
    fun `executor throwing is reported as environment unavailable`() {
        val executor = FakeExecutor { _, _ ->
            throw IllegalStateException("proot 组件不可用：libproot_exec.so 缺失")
        }

        val result = SiteExternalRunner.runWith(executor, "yt-dlp -J x", 1_000L)

        assertFalse(result.ok)
        assertEquals("SITE_EXTERNAL_UNAVAILABLE", result.failureCode)
        assertTrue(result.failureMessage.contains("java.lang.IllegalStateException"))
        assertTrue(result.failureMessage.contains("proot 组件不可用：libproot_exec.so 缺失"))
    }

    @Test
    fun `executor throwing without message still names the exception class`() {
        val executor = FakeExecutor { _, _ -> throw RuntimeException() }

        val result = SiteExternalRunner.runWith(executor, "yt-dlp -J x", 1_000L)

        assertEquals("SITE_EXTERNAL_UNAVAILABLE", result.failureCode)
        assertTrue(result.failureMessage.contains("java.lang.RuntimeException"))
        assertTrue(result.failureMessage.contains("（异常没有 message）"))
    }

    @Test
    fun `stderr is truncated to 300 chars and the message says so`() {
        val executor = FakeExecutor { _, _ ->
            RawExec(exitCode = 2, stdout = "", stderr = "e".repeat(1_000), timedOut = false, durationMs = 3L)
        }

        val result = SiteExternalRunner.runWith(executor, "yt-dlp -J x", 1_000L)

        assertEquals(300, result.stderr.length)
        assertEquals("e".repeat(300), result.stderr)
        assertTrue(result.failureMessage.contains("（stderr 共 1000 字，仅保留前 300 字）"))
    }

    @Test
    fun `failed command with empty stderr still shows the stdout head`() {
        val executor = FakeExecutor { _, _ ->
            RawExec(exitCode = 1, stdout = "fatal: invalid URL", stderr = "", timedOut = false, durationMs = 3L)
        }

        val result = SiteExternalRunner.runWith(executor, "yt-dlp -J x", 1_000L)

        assertEquals("SITE_EXTERNAL_FAILED", result.failureCode)
        assertTrue(result.failureMessage.contains("stderr 为空"))
        assertTrue(result.failureMessage.contains("fatal: invalid URL"))
    }

    @Test
    fun `stdout over 2MB is truncated and the message states the dropped bytes`() {
        val stdout = "a".repeat(3 * 1024 * 1024)

        val result = SiteExternalRunner.runWith(succeeding(stdout), "yt-dlp -J x", 1_000L)

        assertTrue(result.ok)
        assertEquals("", result.failureCode)
        assertEquals(SiteExternalRunner.MAX_STDOUT_BYTES, result.stdout.length)
        // 3MB - 2MB = 1MB 被丢，文案要给出具体数字
        assertTrue(result.failureMessage.contains("保留 2097152 字节"))
        assertTrue(result.failureMessage.contains("截断至少 1048576 字节"))
        assertTrue(result.failureMessage.contains("下游 JSON 会不完整"))
    }

    @Test
    fun `stdout truncation never splits a multi-byte character`() {
        val stdout = "中".repeat(1_000_000)

        val result = SiteExternalRunner.runWith(succeeding(stdout), "yt-dlp -J x", 1_000L)

        // 699050 个汉字 = 2097150 字节，再加一个就超上限
        assertEquals(699_050, result.stdout.length)
        assertTrue(result.stdout.all { it == '中' })
        assertTrue(result.stdout.encodeToByteArray().size <= SiteExternalRunner.MAX_STDOUT_BYTES)
        assertTrue(result.failureMessage.contains("保留 2097150 字节"))
        assertTrue(result.failureMessage.contains("截断至少 902850 字节"))
    }

    @Test
    fun `stdout exactly at the limit is left untouched`() {
        val stdout = "a".repeat(SiteExternalRunner.MAX_STDOUT_BYTES)

        val result = SiteExternalRunner.runWith(succeeding(stdout), "yt-dlp -J x", 1_000L)

        assertEquals(stdout, result.stdout)
        assertEquals("", result.failureMessage)
    }

    @Test
    fun `timeout budget falls back to the default and clamps to the ceiling`() {
        val cases = listOf(
            0L to SiteExternalRunner.DEFAULT_TIMEOUT_MS,
            -5L to SiteExternalRunner.DEFAULT_TIMEOUT_MS,
            5_000L to 5_000L,
            999_999L to SiteExternalRunner.MAX_TIMEOUT_MS,
        )
        for ((requested, expected) in cases) {
            val executor = succeeding()

            SiteExternalRunner.runWith(executor, "yt-dlp -J x", requested)

            assertEquals(expected, executor.received.single().second)
        }
        // 上限与默认值本身也要钉住，集成方按这两个数写文档
        assertEquals(30_000L, SiteExternalRunner.DEFAULT_TIMEOUT_MS)
        assertEquals(120_000L, SiteExternalRunner.MAX_TIMEOUT_MS)
    }
}
