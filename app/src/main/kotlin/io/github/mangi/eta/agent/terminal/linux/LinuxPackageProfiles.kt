package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import androidx.annotation.StringRes
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.terminalEnvironment

internal enum class PackageProfileInstallStage {
    CHECKING,
    DOWNLOADING,
    INSTALLING,
    COMPLETE,
}

internal data class PackageProfileInstallProgress(
    val stage: PackageProfileInstallStage,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    /** 附加说明的资源 id；长耗时的安装用它交代预期时间，为空时回落到 stage 的通用文案。 */
    @param:StringRes val detailRes: Int? = null,
)

internal sealed interface PackageProfileInstallResult {
    data object AlreadyReady : PackageProfileInstallResult
    data object EnvironmentNotReady : PackageProfileInstallResult

    /** 依赖的 profile 尚未安装，按依赖链先装它。 */
    data class DependencyMissing(val profileId: String) : PackageProfileInstallResult
    data object Installed : PackageProfileInstallResult
    data class Failed(val stage: PackageProfileInstallStage) : PackageProfileInstallResult
}

internal data class LinuxPackageSpec(
    val packages: List<String> = emptyList(),
    val managedTool: ManagedLinuxTool? = null,
    val setupScript: String? = null,
)

internal data class LinuxPackageProfile(
    val id: String,
    val markerName: String,
    val revision: Int,
    val specs: Map<LinuxDistribution, LinuxPackageSpec>,
    /** 安装前必须就绪的前置 profile。 */
    val dependsOn: LinuxPackageProfile? = null,
    /** 安装阶段的补充说明；必须是**不带格式化占位符**的完整句子，为空时显示通用文案。 */
    @param:StringRes val installHintRes: Int? = null,
) {
    fun spec(distribution: LinuxDistribution): LinuxPackageSpec = requireNotNull(specs[distribution])
}

internal object LinuxPackageProfiles {
    /** chroot 与 PRoot 均以 HOME=/root 进入 rootfs，Magpie 的配置目录统一落在 /root 下。 */
    private const val MAGPIE_CONFIG_SCRIPT = "mkdir -p /root/.config/magpie"

    /**
     * dsh 与 pnpm 一并装进 /usr/local。
     *
     * 两个参数都是实测必需：
     * - `--prefix /usr/local`：npm 默认全局前缀跟着 node 走（Debian 在 /opt/eta/node/<ver>，
     *   Alpine 在 /usr），不固定就会散落各处，卸载按固定路径删不干净。
     * - `--allow-scripts`：npm 默认拒绝执行安装脚本，node-pty、koffi、protobufjs 这些
     *   原生模块会缺产物，dsh 的终端与子进程能力会坏。这里只放行 dsh 自己需要的四个包。
     */
    private val DSH_INSTALL_SCRIPT =
        "npm install --global --prefix /usr/local --no-fund --no-audit " +
            "--allow-scripts=@deepseek-ai/dsh-subprocess-local,koffi,node-pty,protobufjs " +
            "@deepseek-ai/dsh@0.3.0-rc.1 pnpm@11.28.5\n"

    val PYTHON = LinuxPackageProfile(
        id = "python",
        markerName = AlpineEnvironmentPaths.PYTHON_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.PYTHON_TOOLS_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(
                managedTool = ManagedLinuxTool.UV,
                setupScript = """
                    UV_PYTHON_INSTALL_DIR=/opt/eta/python UV_PYTHON_BIN_DIR=/opt/eta/bin UV_PYTHON_INSTALL_BIN=1 uv python install --default --force
                    ln -sf /opt/eta/python/cpython-3.14-linux-aarch64-gnu/bin/pip /opt/eta/bin/pip
                    ln -sf /opt/eta/python/cpython-3.14-linux-aarch64-gnu/bin/pip3 /opt/eta/bin/pip3
                """.trimIndent(),
            ),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(
                managedTool = ManagedLinuxTool.UV,
                setupScript = """
                    UV_PYTHON_INSTALL_DIR=/opt/eta/python UV_PYTHON_BIN_DIR=/opt/eta/bin UV_PYTHON_INSTALL_BIN=1 uv python install --default --force
                    ln -sf /opt/eta/python/cpython-3.14-linux-aarch64-gnu/bin/pip /opt/eta/bin/pip
                    ln -sf /opt/eta/python/cpython-3.14-linux-aarch64-gnu/bin/pip3 /opt/eta/bin/pip3
                """.trimIndent(),
            ),
        ),
    )
    val NODE = LinuxPackageProfile(
        id = "node",
        markerName = AlpineEnvironmentPaths.NODE_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.NODE_TOOLS_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(
                packages = listOf("nodejs-current", "npm"),
            ),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(
                // Node 官方 arm64 二进制链接 libatomic.so.1，归档安装不含系统依赖，需补装。
                packages = listOf("libatomic1"),
                managedTool = ManagedLinuxTool.NODE,
            ),
        ),
    )
    val SSH = LinuxPackageProfile(
        id = "ssh",
        markerName = AlpineEnvironmentPaths.SSH_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.SSH_TOOLS_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(
                packages = listOf("openssh"),
                setupScript = "ssh-keygen -A >/dev/null 2>&1 || true",
            ),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(
                packages = listOf("openssh-client", "openssh-server"),
                setupScript = "ssh-keygen -A >/dev/null 2>&1 || true",
            ),
        ),
    )
    /**
     * Magpie 模型网关：把上游静态 CLI 放进 rootfs，并预建其配置目录。
     * 发行版无关：静态链接产物在 Alpine 与 Debian 上表现一致。
     */
    val MAGPIE = LinuxPackageProfile(
        id = "magpie",
        markerName = AlpineEnvironmentPaths.MAGPIE_GATEWAY_MARKER,
        revision = AlpineEnvironmentPaths.MAGPIE_GATEWAY_REVISION,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(
                managedTool = ManagedLinuxTool.MAGPIE,
                setupScript = MAGPIE_CONFIG_SCRIPT,
            ),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(
                managedTool = ManagedLinuxTool.MAGPIE,
                setupScript = MAGPIE_CONFIG_SCRIPT,
            ),
        ),
    )
    /**
     * DeepSeek Harness：纯容器托管的外部程序。依赖 Node 提供 npm，
     * dsh 与 pnpm 一起装进 /usr/local，不在 Eta 内集成 provider，也不做能力桥。
     */
    val DSH = LinuxPackageProfile(
        id = "dsh",
        markerName = AlpineEnvironmentPaths.DSH_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.DSH_TOOLS_REVISION,
        dependsOn = NODE,
        installHintRes = R.string.linux_dsh_install_hint,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(setupScript = DSH_INSTALL_SCRIPT),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(setupScript = DSH_INSTALL_SCRIPT),
        ),
    )
    /**
     * Opencode：自包含单文件程序，既不依赖 Node 也不写系统包。
     * 稳定版同时发布 glibc 与 musl 的 arm64 平台包，所以两个发行版都能装
     * （见 [PinnedLinuxToolArtifacts] 的 opencodeArtifact）。
     */
    val OPENCODE = LinuxPackageProfile(
        id = "opencode",
        markerName = AlpineEnvironmentPaths.OPENCODE_TOOLS_MARKER,
        revision = AlpineEnvironmentPaths.OPENCODE_TOOLS_REVISION,
        installHintRes = R.string.linux_opencode_install_hint,
        specs = mapOf(
            LinuxDistribution.ALPINE to LinuxPackageSpec(managedTool = ManagedLinuxTool.OPENCODE),
            LinuxDistribution.DEBIAN to LinuxPackageSpec(managedTool = ManagedLinuxTool.OPENCODE),
        ),
    )
    val ALL = listOf(PYTHON, NODE, SSH, MAGPIE, DSH, OPENCODE)
}

internal fun linuxPackageProfileReady(rootfs: File, profile: LinuxPackageProfile): Boolean {
    val marker = File(rootfs, profile.markerName)
    if (!marker.isFile) return false
    val marked = marker.useLines { lines ->
        lines.any { line -> line.trim() == "profile=${profile.revision}" }
    }
    if (!marked) return false
    // 新布局的程序在宿主工具根里，不在 rootfs。marker 可能残留（工具根被删/旧环境），
    // 按 id 再确认宿主文件还在，否则会「已就绪」但所有命令 127。
    val distribution = LinuxEnvironmentPaths.distributionOf(rootfs.absolutePath) ?: return true
    val toolRoot = TerminalRuntime.toolDistroRoot(distribution) ?: return true
    return when (profile.id) {
        "dsh" -> File(toolRoot, "lib/node_modules/@deepseek-ai/dsh").isDirectory
        "magpie" -> File(toolRoot, "magpie").isFile
        "opencode" -> File(toolRoot, "opencode").isDirectory
        else -> true
    }
}

/** 为当前选中的发行版按需安装单个工具 profile；成功后只写对应完成标记。 */
internal class LinuxPackageProfileInstaller(
    private val context: Context,
    private val distribution: LinuxDistribution,
    private val profile: LinuxPackageProfile,
) {
    private val rootfs = LinuxEnvironmentPaths.rootfsDir(context, distribution)
    private val managedToolInstaller = PinnedLinuxToolInstaller(context)

    fun isReady(): Boolean = linuxPackageProfileReady(rootfs, profile)

    suspend fun install(
        onProgress: suspend (PackageProfileInstallProgress) -> Unit = {},
    ): PackageProfileInstallResult {
        installMutex.lock()
        return try {
            installLocked(onProgress)
        } finally {
            installMutex.unlock()
        }
    }

    private suspend fun installLocked(
        onProgress: suspend (PackageProfileInstallProgress) -> Unit,
    ): PackageProfileInstallResult = withContext(Dispatchers.IO) {
        if (isReady()) return@withContext PackageProfileInstallResult.AlreadyReady
        onProgress(PackageProfileInstallProgress(PackageProfileInstallStage.CHECKING))
        if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath) ||
            !File(rootfs, AlpineEnvironmentPaths.COMMON_TOOLS_MARKER).isFile
        ) {
            return@withContext PackageProfileInstallResult.EnvironmentNotReady
        }
        profile.dependsOn?.let { dependency ->
            if (!linuxPackageProfileReady(rootfs, dependency)) {
                return@withContext PackageProfileInstallResult.DependencyMissing(dependency.id)
            }
        }

        val spec = profile.spec(distribution)
        spec.managedTool?.let { tool ->
            val installed = managedToolInstaller.install(
                tool = tool,
                distribution = distribution,
                rootfs = rootfs,
            ) { downloadedBytes, totalBytes ->
                onProgress(
                    PackageProfileInstallProgress(
                        stage = PackageProfileInstallStage.DOWNLOADING,
                        downloadedBytes = downloadedBytes,
                        totalBytes = totalBytes,
                    ),
                )
            }
            if (!installed) {
                return@withContext PackageProfileInstallResult.Failed(
                    PackageProfileInstallStage.DOWNLOADING,
                )
            }
        }

        val packageHelper = when (distribution) {
            LinuxDistribution.ALPINE -> "/opt/eta/bin/eta-apk"
            LinuxDistribution.DEBIAN -> "/opt/eta/bin/eta-apt"
        }
        onProgress(
            PackageProfileInstallProgress(
                stage = PackageProfileInstallStage.INSTALLING,
                detailRes = profile.installHintRes,
            ),
        )
        if (spec.packages.isNotEmpty()) {
            val installResult = InstallerShellRunner.run(
                command = "$packageHelper install ${spec.packages.joinToString(" ")}",
                timeoutSeconds = INSTALL_TIMEOUT_SECONDS,
                environment = distribution.terminalEnvironment,
                linuxRootfsPath = rootfs.absolutePath,
            )
            if (installResult.exitCode != 0) {
                return@withContext PackageProfileInstallResult.Failed(
                    PackageProfileInstallStage.INSTALLING,
                )
            }
        }

        val activateCommand = buildString {
            append("set -e\n")
            spec.setupScript?.let { script ->
                val adjusted = when (profile.id) {
                    "dsh" -> script.replace("--prefix /usr/local", "--prefix /opt/eta")
                    else -> script
                }
                append(adjusted).append('\n')
            }
            append("cat > /").append(profile.markerName).append(" <<'ETA_PROFILE_EOF'\n")
            append("profile=").append(profile.revision).append('\n')
            append("ETA_PROFILE_EOF\n")
            append("chmod 0644 /").append(profile.markerName).append(" || exit 71")
            append("\nmkdir -p /workspace/eta/manifests/").append(distribution.wireName).append(" || exit 72")
            append("\ncp /").append(profile.markerName)
                .append(" /workspace/eta/manifests/").append(distribution.wireName)
                .append("/").append(profile.markerName).append(" || exit 72")
            // chroot 以 root 写共享树，切到 PRoot（App UID）就改不动了：装完把属主改回 App。
            append("\nchown -R ").append(android.os.Process.myUid()).append(":")
                .append(android.os.Process.myUid())
                .append(" /opt/eta /workspace/eta/manifests 2>/dev/null || true")
        }
        val result = InstallerShellRunner.run(
            command = activateCommand,
            timeoutSeconds = INSTALL_TIMEOUT_SECONDS,
            environment = distribution.terminalEnvironment,
            linuxRootfsPath = rootfs.absolutePath,
        )
        AndroidAgentLogger.info(
            "Package profile action=activate distribution=${distribution.wireName} profile=${profile.id} " +
                "outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} outputChars=${result.output.length}",
        )
        if (result.exitCode != 0) {
            return@withContext PackageProfileInstallResult.Failed(PackageProfileInstallStage.INSTALLING)
        }

        onProgress(PackageProfileInstallProgress(PackageProfileInstallStage.COMPLETE))
        PackageProfileInstallResult.Installed
    }

    companion object {
        private const val INSTALL_TIMEOUT_SECONDS = 600L
        private val installMutex = Mutex()
    }
}
