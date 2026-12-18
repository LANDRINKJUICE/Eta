package io.github.mangi.eta.agent.terminal.linux

import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.core.AndroidAgentLogger

/**
 * 工具根就绪后，旧 rootfs 里的程序副本仍保留在 `/opt/eta` 作为 legacy 回退。
 * 卸载时需要从 Android root shell 删除这些宿主路径；Linux 容器内的 `/opt/eta`
 * 已被 bind 到新工具根，看不到旧副本。
 */
internal object LinuxToolHostCleanup {
    suspend fun remove(rootfsPath: String, relativePaths: List<String>): Boolean {
        if (relativePaths.isEmpty()) return true
        val root = rootfsPath.trimEnd('/')
        val command = "rm -rf " + relativePaths.joinToString(" ") { relative ->
            shellQuote("$root/${relative.trimStart('/')}")
        }
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = CLEANUP_TIMEOUT_SECONDS,
            environment = TerminalEnvironment.ANDROID,
        )
        if (result.exitCode != 0) {
            AndroidAgentLogger.warn(
                "Linux tool host cleanup failed: exitCode=${result.exitCode} paths=${relativePaths.size} " +
                    "outputChars=${result.output.length}",
            )
            return false
        }
        return true
    }

    private const val CLEANUP_TIMEOUT_SECONDS = 30L
}
