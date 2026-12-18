package io.github.mangi.eta.agent.terminal

import java.io.File
import org.json.JSONObject
import io.github.mangi.eta.agent.terminal.linux.AlpineEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfiles
import io.github.mangi.eta.agent.terminal.linux.SharedFolderMount
import io.github.mangi.eta.agent.terminal.linux.SharedFolderMounts
import io.github.mangi.eta.agent.terminal.linux.linuxApkAnalysisReady
import io.github.mangi.eta.agent.terminal.linux.linuxPackageProfileReady

/** 同一次运行固定目录和 Linux 环境；Android 默认身份根据已确认的授权选择。 */
internal data class TerminalExecutionContext(
    val linuxEnvironment: TerminalEnvironment,
    val linuxRootfsPath: String?,
    val userWorkspacePath: String = TerminalRuntime.userWorkspacePath,
    val sharedMounts: List<SharedFolderMount> = emptyList(),
) {
    init {
        require(linuxEnvironment.isLinux)
    }

    val androidWorkspacePath: String
        get() = userWorkspacePath

    val linuxBackend: LinuxExecutionBackend
        get() = LinuxEnvironmentPaths.backendOf(linuxRootfsPath)

    val linuxIdentity: String
        get() = if (linuxBackend == LinuxExecutionBackend.PROOT) "user" else "root"

    val linuxWorkspacePath: String
        get() = TerminalRuntime.LINUX_WORKSPACE_PATH

    val linuxHostWorkspacePath: String
        get() = if (linuxIdentity == "root") TerminalRuntime.workspace("root") else userWorkspacePath

    val linuxReady: Boolean
        get() = LinuxEnvironmentPaths.rootfsReady(linuxRootfsPath)

    val linuxCommonToolsReady: Boolean
        get() = AlpineEnvironmentPaths.commonToolsReady(linuxRootfsPath)

    val linuxInstalledProfiles: List<String>
        get() {
            if (!linuxReady || linuxRootfsPath.isNullOrBlank()) return emptyList()
            val rootfs = File(linuxRootfsPath)
            return buildList {
                LinuxPackageProfiles.ALL.forEach { profile ->
                    if (linuxPackageProfileReady(rootfs, profile)) add(profile.id)
                }
                if (linuxApkAnalysisReady(rootfs)) add(APK_ANALYSIS_PROFILE_ID)
            }
        }

    fun identityFor(environment: TerminalEnvironment, rootAvailable: Boolean): String =
        if (environment.isLinux) linuxIdentity else if (rootAvailable) "root" else "user"

    fun description(rootAvailable: Boolean): String = buildString {
        if (linuxReady) {
            append("本次运行的命令和文件工具共用默认执行上下文：environment=linux（")
        } else {
            append("Linux 工具环境尚未安装（ready=false），不传 environment 时默认为 environment=android；Linux 环境参数：")
        }
        append(linuxEnvironment.wireName)
        append("，backend=")
        append(linuxBackend.wireName)
        append("，identity=")
        append(linuxIdentity)
        append("），工作区=")
        append(JSONObject.quote(linuxWorkspacePath))
        append("（宿主目录 ")
        append(JSONObject.quote(linuxHostWorkspacePath))
        append("，bind mount 同一个物理文件夹，双向实时同步）")
        append("，ready=")
        append(linuxReady)
        append("，common_tools=")
        append(linuxCommonToolsReady)
        append("，profiles=")
        append(linuxInstalledProfiles.ifEmpty { listOf("none") }.joinToString("/"))
        append("。\n")
        append("Android 宿主是显式覆盖：environment=android，identity=")
        append(identityFor(TerminalEnvironment.ANDROID, rootAvailable))
        append("，工作区=")
        append(JSONObject.quote(androidWorkspacePath))
        append("。只有调用 pm/am/dumpsys/settings 等 Android 系统能力、或需要直接操作 Android 宿主路径时才显式切到 android；工作目录不因身份变化而移动。\n")
        if (linuxHostWorkspacePath == androidWorkspacePath) {
            append("与默认 Android 工作区完全同目录，两边修改直接互通。")
        } else {
            append("与默认 Android 工作区不同目录，Android 侧可直接通过 ")
            append(JSONObject.quote(linuxHostWorkspacePath))
            append(" 访问同一文件夹。")
        }
        if (sharedMounts.isEmpty()) {
            append("当前未配置额外共享目录（/workspace/mounts 仅在配置挂载项后挂载）；")
        } else {
            append("已配置的额外共享目录（Linux 挂载点 <-> Android 源目录，底层为同一物理文件夹，双向实时同步）：")
            append(
                sharedMounts.joinToString("，") { mount ->
                    "${JSONObject.quote("${SharedFolderMounts.LINUX_MOUNTS_ROOT}/${mount.name}")} <-> ${JSONObject.quote(mount.sourcePath)}"
                },
            )
            append("；")
        }
        if (linuxBackend == LinuxExecutionBackend.CHROOT) {
            append("chroot 下宿主 \"/storage/emulated/0\"（及符号链接 \"/sdcard\"）与 \"/data/local/tmp\" 已默认挂载至 Linux 同路径。")
        } else {
            append("PRoot 下若已授予所有文件访问权限，宿主 \"/storage/emulated/0\" 也会默认挂载至 Linux 同路径。")
        }
        append("Linux 内 /android 是 Android 共享存储的按需快速通道，与 /storage/emulated/0 指向同一物理目录；需要 Android 读写时才使用，不要把开发文件默认放到这里。")
        append("Linux 路径按 Linux 环境解释。")
    }

    private companion object {
        const val APK_ANALYSIS_PROFILE_ID = "apk_analysis"
    }
}
