package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import android.os.Build
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import io.github.mangi.eta.agent.terminal.EtaLayout
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.shellQuote

internal enum class ManagedLinuxTool {
    UV,
    NODE,
    MAGPIE,
    OPENCODE,
}

internal class PinnedLinuxToolInstaller(
    private val context: Context,
) {
    private val downloader = VerifiedArtifactDownloader()

    private fun toolLayoutReady(): Boolean = EtaLayout.toolLayoutReady(context.filesDir)

    private fun installationRoot(distribution: LinuxDistribution, rootfs: File): File =
        if (toolLayoutReady()) {
            EtaLayout.toolsHost(context.filesDir, distribution)
        } else {
            File(rootfs, "opt/eta")
        }

    private fun binRoot(distribution: LinuxDistribution, rootfs: File): File =
        if (toolLayoutReady()) {
            File(EtaLayout.toolsHost(context.filesDir, distribution), "bin")
        } else {
            File(rootfs, "usr/local/bin")
        }

    private fun containerBinDir(): String = if (toolLayoutReady()) "/opt/eta/bin" else "/usr/local/bin"

    suspend fun install(
        tool: ManagedLinuxTool,
        distribution: LinuxDistribution,
        rootfs: File,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Boolean {
        val artifact = PinnedLinuxToolArtifacts.artifactFor(
            tool = tool,
            distribution = distribution,
            abis = Build.SUPPORTED_ABIS.toList(),
        ) ?: return false
        val archive = File(context.cacheDir, "linux-installer/profiles/${artifact.fileName}.download")
        return try {
            onProgress(0, artifact.sizeBytes)
            if (!downloader.download(artifact, archive, onProgress)) return false
            coroutineContext.ensureActive()
            activate(tool, artifact, archive, rootfs, distribution)
        } catch (_: java.io.IOException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        } finally {
            archive.delete()
        }
    }

    private suspend fun activate(
        tool: ManagedLinuxTool,
        artifact: VerifiedArtifact,
        archive: File,
        rootfs: File,
        distribution: LinuxDistribution,
    ): Boolean {
        if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            return activateRootless(tool, artifact, archive, rootfs, distribution)
        }
        val toolDir = installationRoot(distribution, rootfs)
        val binDir = binRoot(distribution, rootfs)
        val command = when (tool) {
            ManagedLinuxTool.UV -> uvActivationCommand(artifact, archive, toolDir, binDir)
            ManagedLinuxTool.NODE -> nodeActivationCommand(artifact, archive, toolDir, binDir)
            ManagedLinuxTool.MAGPIE -> magpieActivationCommand(archive, toolDir, binDir)
            ManagedLinuxTool.OPENCODE -> opencodeActivationCommand(artifact, archive, toolDir, binDir)
        }
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = 180,
            environment = TerminalEnvironment.ANDROID,
        )
        AndroidAgentLogger.info(
            "Managed Linux tool action=activate tool=${tool.name.lowercase()} version=${artifact.version} " +
                "outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} outputChars=${result.output.length}",
        )
        return result.exitCode == 0
    }

    private suspend fun activateRootless(
        tool: ManagedLinuxTool,
        artifact: VerifiedArtifact,
        archive: File,
        rootfs: File,
        distribution: LinuxDistribution,
    ): Boolean {
        val name = tool.name.lowercase()
        val toolDir = installationRoot(distribution, rootfs)
        val binDir = binRoot(distribution, rootfs)
        if (tool == ManagedLinuxTool.MAGPIE) {
            return activateRootlessMagpie(archive, toolDir, binDir)
        }
        if (tool == ManagedLinuxTool.OPENCODE) {
            return activateRootlessOpenCode(artifact, archive, toolDir, binDir)
        }
        val versions = File(toolDir, name)
        val target = File(versions, artifact.version)
        val staging = File(toolDir, "$name.installing")
        try {
            if (staging.exists() && !staging.deleteRecursively()) return false
            RootlessLinuxInstaller.extract(archive, staging, xz = tool == ManagedLinuxTool.NODE, stripComponents = 1)
            require(versions.mkdirs() || versions.isDirectory)
            if (target.exists() && !target.deleteRecursively()) return false
            if (!staging.renameTo(target)) return false
            val localBin = binDir.apply { mkdirs() }
            when (tool) {
                ManagedLinuxTool.UV -> listOf("uv", "uvx").forEach { command ->
                    File(localBin, command).apply { writeText(uvWrapper(artifact.version, command, containerBinDir())); require(setExecutable(true, false)) }
                }
                ManagedLinuxTool.NODE -> listOf("node", "npm", "npx").forEach { command ->
                    val link = File(localBin, command).toPath()
                    java.nio.file.Files.deleteIfExists(link)
                    java.nio.file.Files.createSymbolicLink(link, java.nio.file.Paths.get("/opt/eta/node/${artifact.version}/bin/$command"))
                }
                ManagedLinuxTool.MAGPIE -> Unit
                // 走 activateRootlessOpenCode 的分支，不会落到这里。
                ManagedLinuxTool.OPENCODE -> Unit
            }
            return true
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    /**
     * Magpie 是单文件静态二进制，不打包也不解压：免 Root 路径直接放到 rootfs 的
     * `opt/eta/magpie`，再在 `usr/local/bin` 建同名可执行入口。
     */
    private fun activateRootlessMagpie(archive: File, toolRoot: File, binRoot: File): Boolean {
        val target = File(toolRoot, "magpie")
        val staging = File(toolRoot, "magpie.installing")
        try {
            target.parentFile?.mkdirs()
            staging.delete()
            // archive 在 cache、staging 在 rootfs，可能跨分区，因此复制而不是移动。
            archive.copyTo(staging, overwrite = true)
            require(staging.setExecutable(true, false))
            if (target.exists() && !target.delete()) return false
            if (!staging.renameTo(target)) return false
            val localBin = binRoot.apply { mkdirs() }
            val entry = File(localBin, "magpie")
            entry.delete()
            entry.writeText(
                """
                #!/bin/sh
                exec /opt/eta/magpie "${'$'}@"
                """.trimIndent() + "\n",
            )
            require(entry.setExecutable(true, false))
            return true
        } finally {
            if (staging.exists()) staging.delete()
        }
    }

    private fun magpieActivationCommand(archive: File, toolRoot: File, binRoot: File): String {
        val toolLayout = toolLayoutReady()
        val target = if (toolLayout) File(toolRoot, "magpie") else File(binRoot, "magpie")
        val entry = File(binRoot, "magpie")
        val magpieWrapper = "#!/bin/sh\nexec /opt/eta/magpie \"${'$'}@\"\n"
        val wrapperCommand = if (toolLayout) {
            "printf %s ${shellQuote(magpieWrapper)} > ${shellQuote(entry.absolutePath)} || exit 71; " +
                "\"${'$'}eta_busybox\" chmod 0755 ${shellQuote(entry.absolutePath)} || exit 71"
        } else {
            ""
        }
        return """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            eta_archive=${shellQuote(archive.absolutePath)}
            eta_target=${shellQuote(target.absolutePath)}
            "${'$'}eta_busybox" mkdir -p ${shellQuote(binRoot.absolutePath)} || exit 66
            "${'$'}eta_busybox" rm -f "${'$'}eta_target" || exit 68
            "${'$'}eta_busybox" cp "${'$'}eta_archive" "${'$'}eta_target" || exit 69
            "${'$'}eta_busybox" chmod 0755 "${'$'}eta_target" || exit 70
            $wrapperCommand
        """.trimIndent()
    }

    /**
     * Opencode 的平台包是 npm tarball，真身只有 `package/bin/opencode` 一个文件
     * （其余是 sourcemap）。按成员解包，既不落地 60 MB 的无用 map，也不用先解整包再挑。
     */
    private fun opencodeActivationCommand(
        artifact: VerifiedArtifact,
        archive: File,
        toolRoot: File,
        binRoot: File,
    ): String {
        val versionsRoot = File(toolRoot, "opencode")
        val target = File(versionsRoot, artifact.version)
        val staging = File(toolRoot, "opencode.installing")
        val entry = File(binRoot, "opencode")
        return """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            eta_archive=${shellQuote(archive.absolutePath)}
            eta_staging=${shellQuote(staging.absolutePath)}
            eta_target=${shellQuote(target.absolutePath)}
            "${'$'}eta_busybox" rm -rf "${'$'}eta_staging"
            "${'$'}eta_busybox" mkdir -p "${'$'}eta_staging" || exit 66
            "${'$'}eta_busybox" tar -xzf "${'$'}eta_archive" -C "${'$'}eta_staging" package/bin/opencode || exit 67
            "${'$'}eta_busybox" mkdir -p ${shellQuote(versionsRoot.absolutePath)} ${shellQuote(binRoot.absolutePath)} || exit 66
            "${'$'}eta_busybox" rm -rf "${'$'}eta_target"
            "${'$'}eta_busybox" mkdir -p "${'$'}eta_target" || exit 66
            "${'$'}eta_busybox" mv "${'$'}eta_staging/package/bin/opencode" "${'$'}eta_target/opencode" || exit 69
            "${'$'}eta_busybox" rm -rf "${'$'}eta_staging"
            "${'$'}eta_busybox" chmod 0755 "${'$'}eta_target/opencode" || exit 70
            printf %s ${shellQuote(opencodeWrapper(artifact.version))} > ${shellQuote(entry.absolutePath)} || exit 71
            "${'$'}eta_busybox" chmod 0755 ${shellQuote(entry.absolutePath)} || exit 71
        """.trimIndent()
    }

    /** 免 Root 路径与 UV 同形：版本目录落在 opt/eta 下，usr/local/bin 放一个纯文本包装脚本。 */
    private suspend fun activateRootlessOpenCode(
        artifact: VerifiedArtifact,
        archive: File,
        toolRoot: File,
        binRoot: File,
    ): Boolean {
        val versions = File(toolRoot, "opencode")
        val target = File(versions, artifact.version)
        val staging = File(toolRoot, "opencode.installing")
        try {
            if (staging.exists() && !staging.deleteRecursively()) return false
            RootlessLinuxInstaller.extract(archive, staging, xz = false)
            require(versions.mkdirs() || versions.isDirectory)
            if (target.exists() && !target.deleteRecursively()) return false
            require(target.mkdirs() || target.isDirectory)
            val binary = File(staging, "package/bin/opencode")
            require(binary.isFile)
            require(binary.copyTo(File(target, "opencode"), overwrite = true).setExecutable(true, false))
            val localBin = binRoot.apply { mkdirs() }
            val entry = File(localBin, "opencode")
            entry.delete()
            entry.writeText(opencodeWrapper(artifact.version))
            require(entry.setExecutable(true, false))
            return true
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    private fun opencodeWrapper(version: String): String = """
        #!/bin/sh
        exec /opt/eta/opencode/$version/opencode "${'$'}@"
    """.trimIndent() + "\n"

    private fun uvActivationCommand(
        artifact: VerifiedArtifact,
        archive: File,
        toolRoot: File,
        binRoot: File,
    ): String {
        val target = File(toolRoot, "uv/${artifact.version}")
        val staging = File(toolRoot, "uv.installing")
        val versionsRoot = target.parentFile!!
        val uvWrapper = uvWrapper(artifact.version, "uv", containerBinDir())
        val uvxWrapper = uvWrapper(artifact.version, "uvx", containerBinDir())
        val uvPath = File(binRoot, "uv")
        val uvxPath = File(binRoot, "uvx")
        return """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            eta_archive=${shellQuote(archive.absolutePath)}
            eta_staging=${shellQuote(staging.absolutePath)}
            eta_target=${shellQuote(target.absolutePath)}
            "${'$'}eta_busybox" rm -rf "${'$'}eta_staging"
            "${'$'}eta_busybox" mkdir -p "${'$'}eta_staging" || exit 66
            "${'$'}eta_busybox" tar -xzf "${'$'}eta_archive" -C "${'$'}eta_staging" --strip-components=1 || exit 67
            "${'$'}eta_busybox" mkdir -p ${shellQuote(versionsRoot.parentFile!!.absolutePath)} ${shellQuote(binRoot.absolutePath)} || exit 66
            "${'$'}eta_busybox" rm -rf ${shellQuote(versionsRoot.absolutePath)}
            "${'$'}eta_busybox" mkdir -p ${shellQuote(versionsRoot.absolutePath)} || exit 66
            "${'$'}eta_busybox" mv "${'$'}eta_staging" "${'$'}eta_target" || exit 69
            "${'$'}eta_busybox" chmod 0755 "${'$'}eta_target/uv" "${'$'}eta_target/uvx" || exit 70
            printf %s ${shellQuote(uvWrapper)} > ${shellQuote(uvPath.absolutePath)} || exit 71
            printf %s ${shellQuote(uvxWrapper)} > ${shellQuote(uvxPath.absolutePath)} || exit 71
            "${'$'}eta_busybox" chmod 0755 ${shellQuote(uvPath.absolutePath)} ${shellQuote(uvxPath.absolutePath)} || exit 71
        """.trimIndent()
    }

    private fun uvWrapper(version: String, command: String, binDir: String): String = """
        #!/bin/sh
        export UV_PYTHON_INSTALL_DIR=/opt/eta/python
        export UV_PYTHON_BIN_DIR=$binDir
        export UV_PYTHON_INSTALL_BIN=1
        export UV_TOOL_DIR=/opt/eta/uv-tools
        export UV_TOOL_BIN_DIR=$binDir
        exec /opt/eta/uv/$version/$command "${'$'}@"
    """.trimIndent() + "\n"

    private fun nodeActivationCommand(
        artifact: VerifiedArtifact,
        archive: File,
        toolRoot: File,
        binRoot: File,
    ): String {
        val target = File(toolRoot, "node/${artifact.version}")
        val staging = File(toolRoot, "node.installing")
        val versionsRoot = target.parentFile!!
        val localBin = binRoot
        return """
            ${AndroidBusyBox.discoveryScript()}
            [ -n "${'$'}eta_busybox" ] || exit 127
            eta_archive=${shellQuote(archive.absolutePath)}
            eta_staging=${shellQuote(staging.absolutePath)}
            eta_target=${shellQuote(target.absolutePath)}
            "${'$'}eta_busybox" rm -rf "${'$'}eta_staging"
            "${'$'}eta_busybox" mkdir -p "${'$'}eta_staging" || exit 66
            "${'$'}eta_busybox" tar -xJf "${'$'}eta_archive" -C "${'$'}eta_staging" --strip-components=1 || exit 67
            "${'$'}eta_busybox" mkdir -p ${shellQuote(versionsRoot.parentFile!!.absolutePath)} ${shellQuote(localBin.absolutePath)} || exit 66
            "${'$'}eta_busybox" rm -rf ${shellQuote(versionsRoot.absolutePath)}
            "${'$'}eta_busybox" mkdir -p ${shellQuote(versionsRoot.absolutePath)} || exit 66
            "${'$'}eta_busybox" mv "${'$'}eta_staging" "${'$'}eta_target" || exit 69
            "${'$'}eta_busybox" ln -sfn ${shellQuote("/opt/eta/node/${artifact.version}/bin/node")} ${shellQuote(File(localBin, "node").absolutePath)} || exit 71
            "${'$'}eta_busybox" ln -sfn ${shellQuote("/opt/eta/node/${artifact.version}/bin/npm")} ${shellQuote(File(localBin, "npm").absolutePath)} || exit 71
            "${'$'}eta_busybox" ln -sfn ${shellQuote("/opt/eta/node/${artifact.version}/bin/npx")} ${shellQuote(File(localBin, "npx").absolutePath)} || exit 71
        """.trimIndent()
    }
}

internal object PinnedLinuxToolArtifacts {
    private const val UV_VERSION = "0.12.7"
    private const val NODE_VERSION = "26.13.1"
    private const val MAGPIE_VERSION = "v0.1.4834"
    private const val MAGPIE_RELEASE_BASE_URL = "https://github.com/yetone/magpie-releases/releases/download"
    private const val GITHUB_PROXY_PREFIX = "https://gh-proxy.com/"
    /**
     * Opencode 稳定版钉死在这里；Debian 取 glibc 平台包，Alpine 取 musl 平台包。
     * 换版本时同步改这两个 sha256 与字节数，再 bump `OPENCODE_TOOLS_REVISION`。
     */
    private const val OPENCODE_VERSION = "2.5.1"
    private const val OPENCODE_GLIBC_SHA256 =
        "c9d41425539eb25d55270ef97ab8ea24275f533d34d2eb08ce7101fb41207b14"
    private const val OPENCODE_GLIBC_BYTES = 131_421_417L
    private const val OPENCODE_MUSL_SHA256 =
        "9e2e606b4a78e98643cc51b160b5d7e78ca656275e8e067b7a37597bd6c8831c"
    private const val OPENCODE_MUSL_BYTES = 130_342_251L

    fun artifactFor(
        tool: ManagedLinuxTool,
        distribution: LinuxDistribution,
        abis: List<String>,
    ): VerifiedArtifact? = when (tool) {
        ManagedLinuxTool.UV -> uvArtifact(distribution, abis)
        ManagedLinuxTool.NODE -> nodeArtifact(distribution, abis)
        ManagedLinuxTool.MAGPIE -> magpieArtifact(abis)
        ManagedLinuxTool.OPENCODE -> opencodeArtifact(distribution, abis)
    }

    /**
     * Opencode 的 arm64 平台包分 glibc 与 musl 两种，按发行版挑：
     * Debian 用 glibc 包，Alpine 用 musl 包。两条都钉了 sha256 与字节数。
     */
    private fun opencodeArtifact(
        distribution: LinuxDistribution,
        abis: List<String>,
    ): VerifiedArtifact? = abis.firstNotNullOfOrNull { abi ->
        when (abi) {
            "arm64-v8a" -> {
                val musl = distribution == LinuxDistribution.ALPINE
                val packageName = if (musl) "@opencode/cli-linux-arm64-musl" else "@opencode/cli-linux-arm64"
                val fileName = if (musl) {
                    "cli-linux-arm64-musl-$OPENCODE_VERSION.tgz"
                } else {
                    "cli-linux-arm64-$OPENCODE_VERSION.tgz"
                }
                val officialUrl = "https://registry.npmjs.org/$packageName/-/$fileName"
                VerifiedArtifact(
                    id = if (musl) "opencode-arm64-musl" else "opencode-arm64",
                    version = OPENCODE_VERSION,
                    fileName = fileName,
                    url = officialUrl,
                    sha256 = if (musl) OPENCODE_MUSL_SHA256 else OPENCODE_GLIBC_SHA256,
                    sizeBytes = if (musl) OPENCODE_MUSL_BYTES else OPENCODE_GLIBC_BYTES,
                    preferredUrls = listOf("https://registry.npmmirror.com/$packageName/-/$fileName"),
                )
            }
            else -> null
        }
    }

    private fun uvArtifact(
        distribution: LinuxDistribution,
        abis: List<String>,
    ): VerifiedArtifact? {
        val libc = if (distribution == LinuxDistribution.ALPINE) "musl" else "gnu"
        return abis.firstNotNullOfOrNull { abi ->
            when (abi) {
                "arm64-v8a" -> uvArtifact(
                    architecture = "aarch64",
                    libc = libc,
                    sha256 = if (libc == "musl") {
                        "6dcf60e3c085de88ace3671b949ca99f0652be561ff5627f0d21394140f041db"
                    } else {
                        "66393193038dd7eb108abd7a218d9cec04ac70ab98242b0720fa94de19223b7c"
                    },
                    sizeBytes = if (libc == "musl") 20_492_921L else 18_594_128L,
                )
                "x86_64" -> uvArtifact(
                    architecture = "x86_64",
                    libc = libc,
                    sha256 = if (libc == "musl") {
                        "3d64d44ed67da7908dc7f5c4d64ebb44bad326fa17f8a0a52fc9a7793017bbe1"
                    } else {
                        "788f18abea7c5f55d6216e4f5613fd89d4d59b631efeec117b2b07fe72f1da21"
                    },
                    sizeBytes = if (libc == "musl") 22_282_878L else 19_419_908L,
                )
                else -> null
            }
        }
    }

    private fun uvArtifact(
        architecture: String,
        libc: String,
        sha256: String,
        sizeBytes: Long,
    ): VerifiedArtifact {
        val fileName = "uv-$architecture-unknown-linux-$libc.tar.gz"
        val officialUrl = "https://github.com/astral-sh/uv/releases/download/$UV_VERSION/$fileName"
        return VerifiedArtifact(
            id = "uv-$architecture-$libc",
            version = UV_VERSION,
            fileName = fileName,
            url = officialUrl,
            sha256 = sha256,
            sizeBytes = sizeBytes,
            preferredUrls = listOf(GITHUB_PROXY_PREFIX + officialUrl),
        )
    }

    /** Magpie 网关的 Linux ARM64 单文件制品；上游以独立 release 仓库发布，只提供静态链接的 CLI 构建。 */
    private fun magpieArtifact(
        abis: List<String>,
    ): VerifiedArtifact? = abis.firstNotNullOfOrNull { abi ->
        when (abi) {
            "arm64-v8a" -> magpieArtifact(
                architecture = "arm64",
                sha256 = "316e26b38798f45b458e871912b7820357a942e3553890ffa9bca082c011f0cb",
                sizeBytes = 96_207_010L,
            )
            else -> null
        }
    }

    private fun magpieArtifact(
        architecture: String,
        sha256: String,
        sizeBytes: Long,
    ): VerifiedArtifact {
        val fileName = "magpie-cli-linux-$architecture"
        val officialUrl = "${MAGPIE_RELEASE_BASE_URL}/${MAGPIE_VERSION}/$fileName"
        return VerifiedArtifact(
            id = "magpie-$architecture",
            version = MAGPIE_VERSION,
            fileName = fileName,
            url = officialUrl,
            sha256 = sha256,
            sizeBytes = sizeBytes,
            preferredUrls = listOf(GITHUB_PROXY_PREFIX + officialUrl),
        )
    }

    private fun nodeArtifact(
        distribution: LinuxDistribution,
        abis: List<String>,
    ): VerifiedArtifact? {
        if (distribution != LinuxDistribution.DEBIAN) return null
        return abis.firstNotNullOfOrNull { abi ->
            when (abi) {
                "arm64-v8a" -> nodeArtifact(
                    architecture = "arm64",
                    sha256 = "89e1853138db51e8b82d3e98ba9c0d3f2956a28e5e55ea1b7e12d25aae92d5dd",
                    sizeBytes = 33_053_848L,
                )
                "x86_64" -> nodeArtifact(
                    architecture = "x64",
                    sha256 = "5c063e46bab0fbc1c17cc445d7ff129cbdcd0471be6ed83b6ab864f8143bc864",
                    sizeBytes = 34_093_052L,
                )
                else -> null
            }
        }
    }

    private fun nodeArtifact(
        architecture: String,
        sha256: String,
        sizeBytes: Long,
    ): VerifiedArtifact {
        val fileName = "node-v$NODE_VERSION-linux-$architecture.tar.xz"
        return VerifiedArtifact(
            id = "node-$architecture",
            version = NODE_VERSION,
            fileName = fileName,
            url = "https://nodejs.org/download/release/v$NODE_VERSION/$fileName",
            sha256 = sha256,
            sizeBytes = sizeBytes,
            preferredUrls = listOf("https://cdn.npmmirror.com/binaries/node/v$NODE_VERSION/$fileName"),
        )
    }
}
