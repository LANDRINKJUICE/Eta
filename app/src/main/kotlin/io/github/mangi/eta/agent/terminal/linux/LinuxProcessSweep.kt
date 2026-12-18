package io.github.mangi.eta.agent.terminal.linux

import io.github.mangi.eta.agent.terminal.shellQuote

/**
 * 停止/卸载时按 `/proc` 扫尾。
 *
 * 旧写法对每个 pid 起 `tr`/`sed` 子进程读 cmdline/environ：这台机器约 950 个进程，
 * 一遍要十几秒，stop 只给 15 秒预算 → 超时 → 判成"没停干净"，表现就是停止失败。
 * 这里用 `grep -a -l` 一次扫完全部 proc 文件，只对命中的 pid 做校验和 kill。
 */
internal object LinuxProcessSweep {
    private fun patterns(values: List<String>): String =
        values.joinToString(" ") { "-e ${shellQuote(it)}" }

    private fun scan(envValues: List<String>, cmdTokens: List<String>, action: String): String {
        val builder = StringBuilder()
        builder.appendLine("self_root=\$(stat -L -c '%d:%i' / 2>/dev/null || true)")
        if (envValues.isNotEmpty()) {
            builder.appendLine(
                "for f in \$(grep -a -l ${patterns(envValues)} /proc/[0-9]*/environ 2>/dev/null); do",
            )
            builder.appendLine("  pid=\${f#/proc/}; pid=\${pid%%/*}")
            builder.appendLine("  [ \"\$pid\" = \"\$\$\" ] && continue")
            builder.appendLine("  $action")
            builder.appendLine("done")
        }
        if (cmdTokens.isNotEmpty()) {
            builder.appendLine(
                "for f in \$(grep -a -l ${patterns(cmdTokens)} /proc/[0-9]*/cmdline 2>/dev/null); do",
            )
            builder.appendLine("  pid=\${f#/proc/}; pid=\${pid%%/*}")
            builder.appendLine("  [ \"\$pid\" = \"\$\$\" ] && continue")
            builder.appendLine(
                "  [ -n \"\$self_root\" ] && " +
                    "[ \"\$(stat -L -c '%d:%i' /proc/\$pid/root 2>/dev/null || true)\" != \"\$self_root\" ] && continue",
            )
            builder.appendLine("  $action")
            builder.appendLine("done")
        }
        return builder.toString()
    }

    /** 命中 `envValues`（如 `ETA_MAGPIE_ROOTFS=...`）或 `cmdTokens`（命令行片段）的进程直接 kill -9。 */
    fun killScript(envValues: List<String>, cmdTokens: List<String>): String =
        scan(envValues, cmdTokens, "kill -9 \"\$pid\" 2>/dev/null")

    /** 只列残留：命中就输出 `<prefix><pid>` 一行。 */
    fun checkScript(envValues: List<String>, cmdTokens: List<String>, prefix: String): String =
        scan(envValues, cmdTokens, "echo \"$prefix\$pid\"")
}
