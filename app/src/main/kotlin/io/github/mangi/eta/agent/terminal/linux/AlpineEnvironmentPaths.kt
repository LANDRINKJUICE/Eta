package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import java.io.File
import io.github.mangi.eta.agent.terminal.LinuxDistribution

/** Eta 管理的 Linux 工具环境路径；内部历史包名不参与对外展示。 */
internal object AlpineEnvironmentPaths {
    const val READY_MARKER = LinuxEnvironmentPaths.READY_MARKER
    const val COMMON_TOOLS_MARKER = ".eta-common-tools-ready"
    const val APK_ANALYSIS_MARKER = ".eta-apk-analysis-ready"
    const val PYTHON_TOOLS_MARKER = ".eta-python-tools-ready"
    const val NODE_TOOLS_MARKER = ".eta-node-tools-ready"
    const val SSH_TOOLS_MARKER = ".eta-ssh-tools-ready"
    const val MAGPIE_GATEWAY_MARKER = ".eta-magpie-gateway-ready"
    const val DSH_TOOLS_MARKER = ".eta-dsh-tools-ready"
    const val OPENCODE_TOOLS_MARKER = ".eta-opencode-tools-ready"
    const val TOOLSET_REVISION = 1
    const val APK_ANALYSIS_REVISION = 1
    const val PYTHON_TOOLS_REVISION = 1
    // revision 2：Debian 规格补装 libatomic1，已就绪环境需重走安装补齐依赖。
    // revision 3：Node 升到 26.13.1（dsh 0.2.3-alpha 的 engines 要求 >=26.13.1）。
    const val NODE_TOOLS_REVISION = 3
    const val SSH_TOOLS_REVISION = 1
    const val MAGPIE_GATEWAY_REVISION = 1
    // revision 3：dsh 从 0.2.3-alpha.3 升到 0.3.0-rc.1（Node 26.13.1 仍满足其 engines 要求）。
    // 已就绪环境需要重走安装才会换到新版本；升级不会冲掉 /root/.dsh 里的面板插件。
    const val DSH_TOOLS_REVISION = 3
    // revision 2：预发布快照换成稳定版 2.5.1（两个 libc 都有平台包），已装用户重走安装。
    // revision 3：启动改为固定端口 + 固定密码（登录态不再每次丢），重装一次以写入新密码。
    const val OPENCODE_TOOLS_REVISION = 3

    fun environmentDir(context: Context): File =
        LinuxEnvironmentPaths.environmentDir(context, LinuxDistribution.ALPINE)

    fun rootfsDir(context: Context): File =
        LinuxEnvironmentPaths.rootfsDir(context, LinuxDistribution.ALPINE)

    fun artifactDir(context: Context): File =
        File(context.cacheDir, "linux-installer/artifacts")

    fun profileStagingDir(context: Context, profile: String): File =
        File(context.cacheDir, "linux-installer/profiles/$profile.installing")

    fun rootfsReady(rootfsPath: String?): Boolean {
        return LinuxEnvironmentPaths.rootfsReady(rootfsPath)
    }

    fun commonToolsReady(rootfsPath: String?): Boolean {
        if (!rootfsReady(rootfsPath)) return false
        val marker = File(rootfsPath, COMMON_TOOLS_MARKER)
        if (!marker.isFile) return false
        return runCatching {
            marker.useLines { lines ->
                lines.any { line -> line.trim() == "toolset=$TOOLSET_REVISION" }
            }
        }.getOrDefault(false)
    }

}
