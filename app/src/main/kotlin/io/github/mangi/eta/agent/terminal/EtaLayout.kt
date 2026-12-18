package io.github.mangi.eta.agent.terminal

import java.io.File

/**
 * Eta 的磁盘布局定义。
 *
 * Linux 侧路径固定：`/workspace`、`/opt/eta`、`/root`、`/tmp`。宿主侧全部在 App 私有目录
 * （filesDir）下；[ensureDirectories] 建出首装时需要的目录。
 */
internal object EtaLayout {
    const val LINUX_WORKSPACE_PATH = "/workspace"
    const val LINUX_ANDROID_SHARE_PATH = "/android"
    const val LINUX_SHARED_MOUNTS_PATH = "/workspace/mounts"
    const val V2_LINUX_DAEMON_PATH = "/workspace/eta/logs/daemon"

    private const val LINUX_TOOL_ROOT_PATH = "/opt/eta"

    private const val WORKSPACE_RELATIVE = "linux/workspace"
    private const val RUNTIME_RELATIVE = "eta-runtime"
    private const val ETA_RELATIVE = "linux/workspace/eta"

    /** 首装时把这些目录建出来：`/workspace`、`/opt/eta`、`/root`、`/tmp` 都映射到它们。 */
    fun ensureDirectories(filesDir: File): Boolean {
        val directories = listOf(
            WORKSPACE_RELATIVE,
            "$ETA_RELATIVE/tools",
            "$ETA_RELATIVE/data",
            "$ETA_RELATIVE/data/home",
            "$ETA_RELATIVE/manifests",
            "$ETA_RELATIVE/staging",
            "$ETA_RELATIVE/tmp",
            "$ETA_RELATIVE/logs",
            RUNTIME_RELATIVE,
        )
        return directories.all { relative ->
            val directory = File(filesDir, relative)
            directory.mkdirs() || directory.isDirectory
        }
    }

    fun workspaceHost(filesDir: File): File = File(filesDir, WORKSPACE_RELATIVE)

    fun etaRootHost(filesDir: File): File = File(filesDir, ETA_RELATIVE)

    fun homeHost(filesDir: File): File = File(etaRootHost(filesDir), "data/home")

    fun toolsHost(filesDir: File, distribution: LinuxDistribution): File =
        File(etaRootHost(filesDir), "tools/${distribution.wireName}")

    fun toolHostPath(filesDir: File, distribution: LinuxDistribution, relative: String): File =
        File(toolsHost(filesDir, distribution), relative)

    fun tmpHost(filesDir: File): File = File(etaRootHost(filesDir), "tmp")

    fun runtimeHost(filesDir: File): File = File(filesDir, RUNTIME_RELATIVE)

    fun linuxToolPath(distribution: LinuxDistribution, relative: String): String =
        "$LINUX_TOOL_ROOT_PATH/$relative"
}
