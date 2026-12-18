package io.github.mangi.eta.agent.terminal.linux

import io.github.mangi.eta.agent.terminal.EtaLayout
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import java.io.File

/**
 * 各 Linux 工具「现场」已安装版本的读取。
 *
 * 不读 [PinnedLinuxToolArtifacts] 的 pin 常量：Magpie 等能自更新
 * （实测 pin v0.1.4834、现场 0.1.6570），读 pin 又成了死版本号。
 * 全部是读文件，不跑子进程。
 */
internal object LinuxToolVersions {
    fun read(rootfs: File): Map<String, String> = read(
        rootfs = rootfs,
        toolRoot = File(rootfs, "opt/eta"),
        dshPrefix = File(rootfs, "usr/local"),
        magpieConfig = File(rootfs, "root/.config/magpie"),
    )

    fun read(rootfs: File, filesDir: File, distribution: LinuxDistribution): Map<String, String> {
        val toolReady = EtaLayout.toolLayoutReady(filesDir)
        return read(
            rootfs = rootfs,
            toolRoot = if (toolReady) EtaLayout.toolsHost(filesDir, distribution) else File(rootfs, "opt/eta"),
            dshPrefix = if (toolReady) EtaLayout.toolsHost(filesDir, distribution) else File(rootfs, "usr/local"),
            magpieConfig = if (EtaLayout.homeLayoutReady(filesDir)) {
                File(EtaLayout.homeHost(filesDir), ".config/magpie")
            } else if (toolReady) {
                File(EtaLayout.toolDataHost(filesDir), "magpie/config/magpie")
            } else {
                File(rootfs, "root/.config/magpie")
            },
        )
    }

    private fun read(
        rootfs: File,
        toolRoot: File,
        dshPrefix: File,
        magpieConfig: File,
    ): Map<String, String> = buildMap {
        uv(toolRoot)?.let { put("uv", it) }
        python(toolRoot)?.let { put("python", it) }
        node(toolRoot)?.let { put("node", it) }
        openCode(toolRoot)?.let { put("opencode", it) }
        dsh(dshPrefix)?.let { put("dsh", it) }
        pnpm(dshPrefix)?.let { put("pnpm", it) }
        magpie(magpieConfig)?.let { put("magpie", it) }
        ssh(rootfs)?.let { put("ssh", it) }
        apk(toolRoot)?.let { put("apk", it) }
    }

    private fun dirs(root: File, relative: String): List<String> =
        File(root, relative).listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty()

    /** 只认形如 1.2.3 的目录名，按数字段比较取最大者（3.15 > 3.14.7）。 */
    private fun highestVersion(names: List<String>): String? = names
        .filter { it.matches(Regex("[0-9]+(?:\\.[0-9]+)+")) }
        .maxWithOrNull { a, b -> compareVersion(a, b) }

    private fun compareVersion(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val c = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    private fun uv(root: File): String? = highestVersion(dirs(root, "uv"))

    private fun node(root: File): String? = highestVersion(dirs(root, "node"))

    private fun openCode(root: File): String? = highestVersion(dirs(root, "opencode"))

    private fun python(root: File): String? = dirs(root, "python")
        .mapNotNull { Regex("^cpython-(.+)-linux.*").find(it)?.groupValues?.get(1) }
        // 跳过 cpython-3.14-linux-… 这种指向补丁版的短名软链，只认 cpython-3.14.7-…。
        .filter { it.count { ch -> ch == '.' } >= 2 }
        .maxWithOrNull { a, b -> compareVersion(a, b) }

    /** dsh 是 npm 全局包：读它的 package.json 的 version 字段。 */
    private fun dsh(prefix: File): String? = runCatching {
        val file = File(prefix, "lib/node_modules/@deepseek-ai/dsh/package.json")
        Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(file.readText())?.groupValues?.get(1)
    }.getOrNull()

    /** pnpm 与 dsh 同一批装在 /usr/local 的 node_modules 下（npm 全局包）。 */
    private fun pnpm(prefix: File): String? = runCatching {
        val file = File(prefix, "lib/node_modules/pnpm/package.json")
        Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(file.readText())?.groupValues?.get(1)
    }.getOrNull()

    /** Magpie 自更新后会写自己的版本文件；别读安装时 pin 的版本。 */
    private fun magpie(config: File): String? = runCatching {
        File(config, "last-version").readText().trim().takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun ssh(rootfs: File): String? = runCatching {
        val dpkg = File(rootfs, "var/lib/dpkg/status")
        if (dpkg.isFile) {
            val lines = dpkg.readLines()
            val start = lines.indexOfFirst { it == "Package: openssh-server" }
            if (start >= 0) {
                val version = lines.asSequence().drop(start).takeWhile { it.isNotBlank() }
                    .firstOrNull { it.startsWith("Version:") }?.substringAfter(":")?.trim()
                if (version != null) return@runCatching version.substringAfterLast(':').substringBefore('-')
            }
        }
        val apkDb = File(rootfs, "lib/apk/db/installed")
        if (apkDb.isFile) {
            val block = apkDb.readText().split("\n\n").firstOrNull { "\nP:openssh\n" in "\n$it\n" }
            block?.lines()?.firstOrNull { it.startsWith("V:") }?.substringAfter("V:")
                ?.substringBefore('-')?.replace('_', '.')
        } else {
            null
        }
    }.getOrNull()

    /** APK 分析：版本在 jadx 的 jar 文件名里（jadx-1.5.6-all.jar）。 */
    private fun apk(root: File): String? = runCatching {
        File(root, "apk-analysis/current/jadx/lib").listFiles()
            ?.firstNotNullOfOrNull { Regex("^jadx-([0-9.]+)-all\\.jar$").find(it.name)?.groupValues?.get(1) }
    }.getOrNull()
}
