package io.github.mangi.eta.agent.terminal.linux

import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.shellQuote

/**
 * 停止/卸载时按 `/proc` 扫尾。
 *
 * 旧写法对每个 pid 起 `tr`/`sed` 子进程读 cmdline/environ：这台机器约 950 个进程，
 * 一遍要十几秒，stop 只给 15 秒预算 → 超时 → 判成"没停干净"，表现就是停止失败。
 * 这里用 `grep -a -l` 一次扫完全部 proc 文件，命中后再逐项核实。
 *
 * 两类匹配：
 *  - envValues：`ETA_<工具>_ROOTFS=<本 rootfs>` 这种环境变量。子进程会继承，所以进程树一次收干净；
 *    grep 命中后用 `grep -Fqx` 核整行，避免路径前缀相同的别的值被误伤。
 *  - 命令行兜底：只认 argv[argvIndex]（与旧实现一致），绝不按整条 cmdline 子串匹配——
 *    否则 `grep /opt/eta/bin/dsh` 这种命令也会被 kill。并且要求 /proc/<pid>/root 与当前 rootfs
 *    同 dev:inode，避免收掉另一个发行版的实例；self_root 拿不到时直接跳过，不做无校验的 kill。
 */
internal object LinuxProcessSweep {
    private fun patterns(values: List<String>): String =
        values.joinToString(" ") { "-e ${shellQuote(it)}" }

    private fun scan(
        envValues: List<String>,
        grepTokens: List<String>,
        argvIndex: Int,
        argvCases: String,
        action: String,
    ): String = buildString {
        appendLine("command -v grep >/dev/null 2>&1 || exit 127")
        appendLine("self_root=\$(stat -L -c '%d:%i' / 2>/dev/null || true)")
        if (envValues.isNotEmpty()) {
            appendLine("for f in \$(grep -a -l ${patterns(envValues)} /proc/[0-9]*/environ 2>/dev/null); do")
            appendLine("  pid=\${f#/proc/}; pid=\${pid%%/*}")
            appendLine("  [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("  tr '\\0' '\\n' < /proc/\$pid/environ 2>/dev/null | grep -Fqx ${patterns(envValues)} || continue")
            appendLine("  $action")
            appendLine("done")
        }
        if (grepTokens.isNotEmpty()) {
            appendLine("for f in \$(grep -a -l ${patterns(grepTokens)} /proc/[0-9]*/cmdline 2>/dev/null); do")
            appendLine("  pid=\${f#/proc/}; pid=\${pid%%/*}")
            appendLine("  [ \"\$pid\" = \"\$\$\" ] && continue")
            appendLine("  [ -n \"\$self_root\" ] || continue")
            appendLine("  [ \"\$(stat -L -c '%d:%i' /proc/\$pid/root 2>/dev/null || true)\" = \"\$self_root\" ] || continue")
            appendLine("  arg=\$(tr '\\0' '\\n' < /proc/\$pid/cmdline 2>/dev/null | sed -n '${argvIndex + 1}p')")
            appendLine("  case \"\$arg\" in")
            appendLine("    $argvCases) ;;")
            appendLine("    *) continue ;;")
            appendLine("  esac")
            appendLine("  $action")
            appendLine("done")
        }
    }

    /** 环境变量命中的进程 + argv 位置命中的进程，直接 kill -9。 */
    fun killScript(envValues: List<String>, grepTokens: List<String>, argvIndex: Int, argvCases: String): String =
        scan(envValues, grepTokens, argvIndex, argvCases, "kill -9 \"\$pid\" 2>/dev/null")

    /**
     * 只按环境变量（`ETA_<工具>_ROOTFS=<本 rootfs>`）判断这个 rootfs 的工具进程是否还在。
     * 守护记录里的 pid 探活失败时的兜底：插件/自更新重启过进程，pid 变了但记录还没更新。
     */
    suspend fun anyAlive(
        envValues: List<String>,
        timeoutSeconds: Long,
        environment: TerminalEnvironment,
        linuxRootfsPath: String,
    ): Boolean {
        val prefix = "ETA_SWEEP_ALIVE:"
        val result = InstallerShellRunner.run(
            command = checkScript(envValues, emptyList(), 0, "", prefix),
            timeoutSeconds = timeoutSeconds,
            environment = environment,
            linuxRootfsPath = linuxRootfsPath,
        )
        if (result.exitCode != 0) return false
        return result.output.lineSequence().any { it.trim().startsWith(prefix) }
    }

    /** 只列残留：命中就输出 `<prefix><pid>` 一行。 */
    fun checkScript(
        envValues: List<String>,
        grepTokens: List<String>,
        argvIndex: Int,
        argvCases: String,
        prefix: String,
    ): String = scan(envValues, grepTokens, argvIndex, argvCases, "echo \"$prefix\$pid\"")
}
