package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.ShellProcessSupervisor
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.ProotCommandBuilder
import io.github.mangi.eta.agent.terminal.runOneShotShell
import io.github.mangi.eta.agent.terminal.terminalEnvironment
import io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository

/**
 * 一次外部执行的完整结果。
 *
 * 契约：`stdout` 最多 2MB（UTF-8 字节）、`stderr` 最多 300 字、`command` 是原样回显的实际命令；
 * 成功时 `failureCode` 为空串，`failureMessage` 只在 stdout 被截断时有内容。
 */
internal data class ExternalResult(
    val ok: Boolean,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val command: String,
    val durationMs: Long,
    val timedOut: Boolean,
    val failureCode: String,
    val failureMessage: String,
)

/**
 * 真正执行命令的地方；抽成接口是为了单测能注入假实现。
 *
 * 约定：启动不了（环境不可用）必须抛异常。[RawExec] 没有字段能表达「根本没跑起来」，
 * 而非零退出码在 [SiteExternalRunner] 里一律按「命令跑完了但失败」分类，
 * 混在一起会让「proot 没起来」被报成「yt-dlp 不存在」。
 */
internal fun interface ExternalCommandExecutor {
    fun exec(command: String, timeoutMs: Long): RawExec
}

/** 执行器交付的原始结果；stdout 不在这里截断，由 [SiteExternalRunner] 统一按 2MB 收口并记账。 */
internal data class RawExec(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean,
    val durationMs: Long,
)

/** 没跑起来时的退出码：命令从未被执行，与终端链路「无法启动进程」的取值一致。 */
private const val NOT_RUN_EXIT_CODE = -1

private const val NOT_FOUND_EXIT_CODE = 127

// runOneShotShell 的哨兵退出码，真实命令不会返回负数。
private const val SHELL_START_FAILED = -1
private const val SHELL_TIMED_OUT = -2
private const val SHELL_SUPERVISOR_CLOSING = -3

/** 执行链路在 stderr 里声明「环境没起来」的标记；它们都带 127 退出码，不拦下会被误判成命令不存在。 */
private val ENVIRONMENT_MARKERS = listOf(
    "ETA_PROOT_UNAVAILABLE",
    "ETA_LINUX_ENVIRONMENT_NOT_READY",
    "ETA_LINUX_BUSYBOX_MISSING",
)

private fun elapsedMs(startedAtNanos: Long): Long =
    ((System.nanoTime() - startedAtNanos) / 1_000_000L).coerceAtLeast(0L)

/**
 * `mode=external` 的执行入口：跑一条命令，把 stdout 原样交给后续 extract / card / output 管线。
 *
 * 分类与截断全部在 [runWith] 里、只用 kotlin 标准库，单测因此能在 JVM 直接跑；
 * 碰 Android / Linux 环境的只有 [run] 背后的默认执行器。
 */
internal object SiteExternalRunner {

    const val CODE_UNAVAILABLE = "SITE_EXTERNAL_UNAVAILABLE"
    const val CODE_EMPTY_COMMAND = "SITE_EXTERNAL_EMPTY_COMMAND"
    const val CODE_TIMEOUT = "SITE_EXTERNAL_TIMEOUT"
    const val CODE_NOT_FOUND = "SITE_EXTERNAL_NOT_FOUND"
    const val CODE_FAILED = "SITE_EXTERNAL_FAILED"

    const val DEFAULT_TIMEOUT_MS = 30_000L
    const val MAX_TIMEOUT_MS = 120_000L
    const val MAX_STDOUT_BYTES = 2 * 1024 * 1024
    const val MAX_STDERR_CHARS = 300

    /**
     * 同步阻塞（要等子进程结束），调用方必须在后台线程上调用。
     *
     * 走 Linux 环境而不是宿主直跑：yt-dlp / RSSHub 装在容器里，宿主 shell 没有 Python / Node；
     * 链路与终端工具完全一致，上游更新只要在容器里 `uv pip install -U` / `npm up`，不用改这里的代码。
     * 以后要换后端（例如宿主直跑）只需换 [ExternalCommandExecutor] 的实现，[runWith] 的分类与截断不用动。
     */
    fun run(context: Context, command: String, timeoutMs: Long): ExternalResult =
        runWith(LinuxEnvironmentExecutor(context), command, timeoutMs)

    /**
     * 执行器交付的 stdout 视为完整输出，由这里统一截断到 2MB 并记账。
     *
     * 生产执行器为了兜住内存会自己丢掉超量字节，而 [RawExec] 没有字段能传「执行器层丢了多少」，
     * 所以丢弃量只能给下界，文案写的是「至少」。
     */
    fun runWith(executor: ExternalCommandExecutor, command: String, timeoutMs: Long): ExternalResult {
        if (command.isBlank()) {
            return notExecuted(
                CODE_EMPTY_COMMAND,
                "command 为空或只有空白（共 ${command.length} 个字符），没有可执行的命令；" +
                    "请在站点 JSON 的 request.command 里填命令",
                command,
            )
        }
        // 0 / 负数是「站点没声明超时」而不是「立刻超时」；超上限按上限算，免得一条命令把执行线程占满两分钟以上。
        val budgetMs = if (timeoutMs <= 0L) DEFAULT_TIMEOUT_MS else timeoutMs.coerceAtMost(MAX_TIMEOUT_MS)
        val startedAt = System.nanoTime()
        val raw = try {
            executor.exec(command, budgetMs)
        } catch (error: Throwable) {
            // 执行器用异常表示「环境起不来」；不接住的话集成方只会拿到一个没分类的崩溃。
            // 线程被取消时恢复中断位，否则外层 runInterruptible 会把「已取消」当成「命令跑完了」。
            if (error is InterruptedException) Thread.currentThread().interrupt()
            return notExecuted(
                CODE_UNAVAILABLE,
                "外部执行环境不可用：${error.javaClass.name}: ${error.message ?: "（异常没有 message）"}；" +
                    "请先在「终端 → Linux 环境」确认环境已安装并就绪",
                command,
                elapsedMs(startedAt),
            )
        }

        val cut = cutUtf8(raw.stdout, MAX_STDOUT_BYTES)
        val truncation = if (cut.droppedBytes > 0L) {
            "stdout 超过 2MB 上限（$MAX_STDOUT_BYTES 字节）：保留 ${cut.keptBytes} 字节，" +
                "截断至少 ${cut.droppedBytes} 字节，下游 JSON 会不完整"
        } else {
            ""
        }
        val (code, reason) = when {
            raw.timedOut -> CODE_TIMEOUT to
                "命令执行超时：超过 $budgetMs ms 仍未结束，已终止进程；command=$command；${evidence(raw)}"
            raw.exitCode == 0 -> "" to ""
            // exit 0 优先于 stderr 里的 "not found"：上游把「可选插件没装」当警告打出来时，命令其实是成功的。
            raw.exitCode == NOT_FOUND_EXIT_CODE || raw.stderr.contains("not found", ignoreCase = true) ->
                CODE_NOT_FOUND to
                    "命令「${missingCommandName(command, raw.stderr)}」不存在（exit=${raw.exitCode}）；${evidence(raw)}"
            else -> CODE_FAILED to "命令失败：exit=${raw.exitCode}；${evidence(raw)}"
        }
        return ExternalResult(
            ok = code.isEmpty(),
            exitCode = raw.exitCode,
            stdout = cut.kept,
            stderr = raw.stderr.take(MAX_STDERR_CHARS),
            command = command,
            durationMs = raw.durationMs,
            timedOut = raw.timedOut,
            failureCode = code,
            failureMessage = listOf(reason, truncation).filter { it.isNotEmpty() }.joinToString("；"),
        )
    }

    private fun notExecuted(code: String, message: String, command: String, durationMs: Long = 0L) = ExternalResult(
        ok = false,
        exitCode = NOT_RUN_EXIT_CODE,
        stdout = "",
        stderr = "",
        command = command,
        durationMs = durationMs,
        timedOut = false,
        failureCode = code,
        failureMessage = message,
    )

    /** 失败证据：stderr 优先；stderr 空时补 stdout 头部，否则「exit=1 且没有任何输出」没法定位。 */
    private fun evidence(raw: RawExec): String {
        val stderr = raw.stderr.take(MAX_STDERR_CHARS)
        if (stderr.isNotBlank()) {
            val tail = if (raw.stderr.length > MAX_STDERR_CHARS) {
                "（stderr 共 ${raw.stderr.length} 字，仅保留前 $MAX_STDERR_CHARS 字）"
            } else {
                ""
            }
            return "stderr：$stderr$tail"
        }
        return "stderr 为空；stdout 前 $MAX_STDERR_CHARS 字：${raw.stdout.take(MAX_STDERR_CHARS)}"
    }

    /**
     * shell 的 not found 行里点名了真正缺失的那个命令（管道里缺的往往是第二个），
     * 取不到才退回命令的首个词。
     */
    private fun missingCommandName(command: String, stderr: String): String =
        NOT_FOUND_LINE.find(stderr)?.groupValues?.get(1)
            ?: command.trimStart().takeWhile { !it.isWhitespace() }

    private val NOT_FOUND_LINE = Regex("""(\S+): (?:command )?not found""", RegexOption.IGNORE_CASE)

    private data class Utf8Cut(val kept: String, val keptBytes: Long, val droppedBytes: Long)

    /**
     * 按 UTF-8 字节数截断，且不拆多字节字符。
     *
     * 按字节而不是按字符：上限的用途是兜住内存，按字符算 CJK 输出会占到 3 倍。
     * 逐字符累加而不是先 encodeToByteArray：后者会再复制一份整段输出。
     */
    private fun cutUtf8(text: String, limitBytes: Int): Utf8Cut {
        var total = 0L
        var keptChars = 0
        var keptBytes = 0L
        var overLimit = false
        var index = 0
        while (index < text.length) {
            val char = text[index]
            val paired = char.isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()
            val charCount = if (paired) 2 else 1
            val byteCount = when {
                paired -> 4
                char.code < 0x80 -> 1
                char.code < 0x800 -> 2
                else -> 3
            }
            if (!overLimit) {
                if (total + byteCount <= limitBytes) {
                    keptChars = index + charCount
                    keptBytes = total + byteCount
                } else {
                    overLimit = true
                }
            }
            total += byteCount
            index += charCount
        }
        if (total <= limitBytes) return Utf8Cut(text, total, 0L)
        return Utf8Cut(text.substring(0, keptChars), keptBytes, total - keptBytes)
    }

    /**
     * 生产执行器：复用 [runOneShotShell]——现有唯一「同步跑一条命令、stdout/stderr 分离、
     * 超时回收整棵进程树」的入口，Linux 环境下它经 [ShellProcessSupervisor] 走 proot / chroot。
     *
     * 与宿主直跑的差别：命令在容器的 rootfs 里执行（PATH、Python、Node 都来自容器），cwd 是 `/workspace`；
     * 宿主直跑拿不到这些上游。代价是链路更重（proot / su），起不来时必须转成
     * `SITE_EXTERNAL_UNAVAILABLE` 而不是让 127 退出码冒充「命令不存在」。
     */
    private class LinuxEnvironmentExecutor(context: Context) : ExternalCommandExecutor {

        private val appContext = context.applicationContext

        override fun exec(command: String, timeoutMs: Long): RawExec {
            val target = resolveTarget()
            val startedAt = System.nanoTime()
            val result = runOneShotShell(
                processSupervisor = ShellProcessSupervisor(),
                identity = target.identity,
                command = command,
                // 现有入口以秒计时，向上取整，免得 1.5s 的预算被缩成 1s。
                timeoutSeconds = ((timeoutMs + 999L) / 1_000L).coerceAtLeast(1L),
                environment = target.environment,
                linuxRootfsPath = target.rootfsPath,
                maxOutputBytes = EXECUTOR_STDOUT_CAP_BYTES,
            )
            // 超时时 runOneShotShell 用 stderr 传哨兵文案，真实 stderr 已被它丢弃；
            // 原样回显会让人以为命令自己打了「命令执行超时」，超时信息由 failureCode / timedOut 表达。
            val stderr = if (result.exitCode == SHELL_TIMED_OUT) "" else result.stderr.decodeToString()
            val where = "rootfs=${target.rootfsPath}，backend=${target.backend.wireName}，identity=${target.identity}"
            when (result.exitCode) {
                SHELL_START_FAILED -> throw IllegalStateException(
                    "无法启动进程（$where）：rootfs 就绪标记在，但进程没起来，" +
                        "常见原因是 su 不可用、proot 组件缺失或进程归属校验失败；请在「终端 → Linux 环境」重新初始化环境",
                )
                SHELL_SUPERVISOR_CLOSING -> throw IllegalStateException(
                    "终端进程管理器正在关闭（$where），本次执行被取消；请稍后重试",
                )
            }
            val marker = ENVIRONMENT_MARKERS.firstOrNull { it in stderr }
            if (marker != null) {
                throw IllegalStateException(
                    "执行链路报告环境未就绪（$marker；$where）：请在「终端 → Linux 环境」重新安装或初始化环境",
                )
            }
            return RawExec(
                exitCode = result.exitCode,
                stdout = result.output.decodeToString(),
                stderr = stderr,
                timedOut = result.exitCode == SHELL_TIMED_OUT,
                durationMs = elapsedMs(startedAt),
            )
        }

        private fun resolveTarget(): Target {
            val distribution = LinuxEnvironmentSettingsRepository.current(appContext)
            val rootfsPath = LinuxEnvironmentPaths.rootfsDir(appContext, distribution).absolutePath
            if (!LinuxEnvironmentPaths.rootfsReady(rootfsPath)) {
                val others = LinuxDistribution.entries
                    .filter { it != distribution }
                    .filter { LinuxEnvironmentPaths.rootfsReady(LinuxEnvironmentPaths.rootfsDir(appContext, it).absolutePath) }
                    .map { it.wireName }
                val fix = if (others.isEmpty()) {
                    "请先在「终端 → Linux 环境」安装 ${distribution.wireName}"
                } else {
                    "已就绪的发行版：${others.joinToString("、")}；请在「终端 → Linux 环境」切换过去，或安装 ${distribution.wireName}"
                }
                throw IllegalStateException(
                    "当前发行版 ${distribution.wireName} 的 rootfs 未就绪：$rootfsPath 下没有 " +
                        "${LinuxEnvironmentPaths.READY_MARKER}；$fix",
                )
            }
            val backend = LinuxEnvironmentPaths.backendOf(rootfsPath)
            if (backend == LinuxExecutionBackend.PROOT && !ProotCommandBuilder.available()) {
                throw IllegalStateException(
                    "proot 组件不可用：nativeLibraryDir 下没有可执行的 libproot_exec.so / libproot_loader.so（rootfs=$rootfsPath）；" +
                        "请重装 App 以恢复随包原生组件",
                )
            }
            if (backend == LinuxExecutionBackend.CHROOT && !TerminalRuntime.rootAvailable) {
                throw IllegalStateException(
                    "rootfs $rootfsPath 是 chroot 后端，需要 Root，但当前没有 Root 授权；" +
                        "请授权 Root，或改用免 Root（proot）后端重新安装 Linux 环境",
                )
            }
            val environment = distribution.terminalEnvironment
            return Target(environment, rootfsPath, backend, TerminalRuntime.defaultIdentity(environment, rootfsPath))
        }

        private data class Target(
            val environment: TerminalEnvironment,
            val rootfsPath: String,
            val backend: LinuxExecutionBackend,
            val identity: String,
        )

        private companion object {
            /**
             * 执行器层读到的上限是 2MB 的两倍多 1 字节，而不是 2MB+1：
             * [RawExec] 传不出执行器层丢掉的量，[SiteExternalRunner] 只能报「至少截断多少」，
             * 读得太少这个下界永远是 1 字节，模型会以为输出只是刚好超线。
             */
            const val EXECUTOR_STDOUT_CAP_BYTES = SiteExternalRunner.MAX_STDOUT_BYTES * 2 + 1
        }
    }
}
