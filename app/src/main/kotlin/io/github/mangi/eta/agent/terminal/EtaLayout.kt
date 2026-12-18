package io.github.mangi.eta.agent.terminal

import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File

internal enum class EtaLayoutMode(val wireName: String) {
    LEGACY("legacy"),
    V2("v2"),
}

/**
 * Eta 的磁盘布局定义。
 *
 * Linux 侧路径保持稳定：工作区始终是 `/workspace`，工具根始终是 `/opt/eta`。
 * 宿主侧保留 legacy 与 v2 两套：legacy 维持旧工作区与 rootfs 内工具路径，
 * v2 的目标是把工作区、工具程序、数据、清单、暂存和运行时收进 App 私有目录；
 * 当前阶段先迁移工作区与运行时，工具程序/数据随后迁移。迁移完成前始终使用 legacy，
 * 保证旧安装和 dsh 可以正常启动。
 */
internal object EtaLayout {
    const val VERSION_FILE_NAME = "eta-layout.version"
    const val VERSION_V2 = "2"
    const val TOOL_LAYOUT_VERSION_FILE_NAME = "eta-tool-layout.version"
    const val VERSION_TOOL_V2 = "2"
    const val HOME_LAYOUT_VERSION_FILE_NAME = "eta-home-layout.version"
    const val VERSION_HOME_V2 = "2"

    const val LINUX_WORKSPACE_PATH = "/workspace"
    const val LINUX_TOOL_ROOT_PATH = "/opt/eta"
    const val LINUX_TOOL_DATA_PATH = "/workspace/eta/data"
    const val LINUX_TOOL_MANIFESTS_PATH = "/workspace/eta/manifests"
    const val LINUX_TOOL_STAGING_PATH = "/workspace/eta/staging"
    const val LINUX_TOOL_TMP_PATH = "/workspace/eta/tmp"
    const val LINUX_TOOL_LOGS_PATH = "/workspace/eta/logs"
    const val LINUX_COOKIE_PATH = "/workspace/eta/data/eta/cookies"
    const val LINUX_ANDROID_SHARE_PATH = "/workspace/eta/android"
    const val LINUX_SHARED_MOUNTS_PATH = "/workspace/mounts"

    const val LEGACY_ROOT_WORKSPACE_PATH = "/data/local/tmp/eta"
    const val LEGACY_LINUX_DAEMON_PATH = "/workspace/daemon"
    const val LEGACY_ANDROID_DAEMON_PATH = "/data/local/tmp/eta/daemon"
    const val LEGACY_ANDROID_COOKIE_PATH = "/data/local/tmp/eta/.eta-cookies"
    const val LEGACY_LINUX_COOKIE_PATH = "/root/.eta/cookies"
    const val LEGACY_ANDROID_MOUNTS_PATH = "/data/local/tmp/eta/mounts"
    const val V2_LINUX_DAEMON_PATH = "/workspace/eta/logs/daemon"

    private const val V2_WORKSPACE_RELATIVE = "linux/workspace"
    private const val V2_RUNTIME_RELATIVE = "eta-runtime"
    private const val V2_ETA_RELATIVE = "linux/workspace/eta"

    fun versionFile(filesDir: File): File = File(filesDir, VERSION_FILE_NAME)

    fun toolLayoutVersionFile(filesDir: File): File = File(filesDir, TOOL_LAYOUT_VERSION_FILE_NAME)

    fun homeLayoutVersionFile(filesDir: File): File = File(filesDir, HOME_LAYOUT_VERSION_FILE_NAME)

    fun homeHost(filesDir: File): File = File(etaRootHost(filesDir), "data/home")

    fun homeLayoutReady(filesDir: File): Boolean {
        if (mode(filesDir) != EtaLayoutMode.V2) return false
        if (!toolLayoutReady(filesDir)) return false
        val file = homeLayoutVersionFile(filesDir)
        if (!file.isFile) return false
        val value = try {
            file.readText().trim()
        } catch (failure: Exception) {
            AndroidAgentLogger.warn("Eta home layout version read failed: ${failure.javaClass.simpleName}")
            return false
        }
        return value == VERSION_HOME_V2 && homeHost(filesDir).isDirectory
    }

    fun toolLayoutReady(filesDir: File): Boolean {
        if (mode(filesDir) != EtaLayoutMode.V2) return false
        val file = toolLayoutVersionFile(filesDir)
        if (!file.isFile) return false
        val value = try {
            file.readText().trim()
        } catch (failure: Exception) {
            AndroidAgentLogger.warn("Eta tool layout version read failed: ${failure.javaClass.simpleName}")
            return false
        }
        if (value != VERSION_TOOL_V2) return false
        return File(etaRootHost(filesDir), "tools").isDirectory
    }

    fun mode(filesDir: File): EtaLayoutMode {
        val file = versionFile(filesDir)
        if (!file.isFile) return EtaLayoutMode.LEGACY
        val value = try {
            file.readText().trim()
        } catch (failure: Exception) {
            AndroidAgentLogger.warn("Eta layout version read failed: ${failure.javaClass.simpleName}")
            return EtaLayoutMode.LEGACY
        }
        if (value != VERSION_V2) return EtaLayoutMode.LEGACY
        if (!File(filesDir, V2_WORKSPACE_RELATIVE).isDirectory) {
            AndroidAgentLogger.warn("Eta layout version v2 marked but workspace is missing; keeping legacy")
            return EtaLayoutMode.LEGACY
        }
        return EtaLayoutMode.V2
    }

    fun workspaceHost(filesDir: File, mode: EtaLayoutMode = mode(filesDir)): File =
        when (mode) {
            EtaLayoutMode.LEGACY -> TerminalPrivateStorage.workspace(filesDir)
            EtaLayoutMode.V2 -> File(filesDir, V2_WORKSPACE_RELATIVE)
        }

    fun etaRootHost(filesDir: File): File = File(filesDir, V2_ETA_RELATIVE)

    fun toolsHost(filesDir: File, distribution: LinuxDistribution): File =
        File(etaRootHost(filesDir), "tools/${distribution.wireName}")

    fun toolHostPath(filesDir: File, distribution: LinuxDistribution, relative: String): File =
        File(toolsHost(filesDir, distribution), relative)

    fun toolDataHost(filesDir: File): File = File(etaRootHost(filesDir), "data")

    fun manifestsHost(filesDir: File): File = File(etaRootHost(filesDir), "manifests")

    fun stagingHost(filesDir: File): File = File(etaRootHost(filesDir), "staging")

    fun tmpHost(filesDir: File): File = File(etaRootHost(filesDir), "tmp")

    fun logsHost(filesDir: File): File = File(etaRootHost(filesDir), "logs")

    fun androidShareHost(filesDir: File): File = File(etaRootHost(filesDir), "android")

    fun runtimeHost(filesDir: File): File = File(filesDir, V2_RUNTIME_RELATIVE)

    fun linuxToolBinPath(distribution: LinuxDistribution): String =
        "$LINUX_TOOL_ROOT_PATH/bin"

    fun linuxToolPath(distribution: LinuxDistribution, relative: String): String =
        "$LINUX_TOOL_ROOT_PATH/$relative"

    fun linuxDataPath(relative: String): String = "$LINUX_TOOL_DATA_PATH/$relative"
}
