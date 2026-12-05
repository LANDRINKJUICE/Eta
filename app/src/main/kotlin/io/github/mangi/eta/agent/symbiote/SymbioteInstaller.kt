package io.github.mangi.eta.agent.symbiote

import android.content.Context
import android.net.Uri
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * 本地 Symbiote 包安装器。
 *
 * 只接受 zip：`manifest.json` 放在根目录，或唯一一级子目录里；
 * 同目录可带 `script.bsh`、`icon.png`、`rules.json`。
 *
 * 解压到 staging 后先校验，再替换 `filesDir/symbiotes/<id>`，最后同步索引。
 * 校验失败时目标目录保持原样，不会留下半装状态。
 */
internal object SymbioteInstaller {
    private const val ROOT_DIR = "symbiotes"
    private const val MAX_ENTRIES = 200
    private const val MAX_TOTAL_BYTES = 8L * 1024 * 1024
    private const val MAX_ENTRY_BYTES = 2L * 1024 * 1024
    private val ID_PATTERN = Regex("[a-zA-Z0-9._-]{1,64}")
    private val PACKAGE_PATTERN = Regex("[a-zA-Z0-9._]+")

    fun installZip(context: Context, uri: Uri): String {
        val root = File(context.filesDir, ROOT_DIR).apply { mkdirs() }
        val stagingRoot = File(root, ".staging").apply { mkdirs() }
        val staging = File(stagingRoot, UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("无法读取 zip")
            input.use { stream -> extractZip(stream, staging) }

            val manifestDir = findManifestDir(staging)
                ?: error("zip 根目录缺少 manifest.json")
            val meta = SymbioteManifestReader.readOne(manifestDir)
                ?: error("manifest.json 解析失败")
            require(ID_PATTERN.matches(meta.id)) { "插件 id 不合法: ${meta.id}" }
            require(meta.target.isNotEmpty()) { "插件 target 为空" }
            require(meta.target.all { PACKAGE_PATTERN.matches(it) }) { "target 包名不合法" }
            when (meta.engine) {
                SymbioteMeta.ENGINE_RULES -> require(meta.rules.isNotEmpty()) { "rules 为空" }
                SymbioteMeta.ENGINE_BEANSHELL -> require(!meta.script.isNullOrBlank()) { "script 为空" }
                else -> error("未知引擎: ${meta.engine}")
            }

            val target = File(root, meta.id)
            val backup = File(root, ".backup-${meta.id}-${System.currentTimeMillis()}")
            if (target.exists() && !target.renameTo(backup)) {
                error("无法替换旧版本: ${meta.id}")
            }
            if (!manifestDir.renameTo(target)) {
                backup.renameTo(target)
                error("安装失败: ${meta.id}")
            }
            backup.deleteRecursively()
            SymbioteStore.syncRuntimes(context)
            return meta.id
        } catch (throwable: Throwable) {
            AndroidAgentLogger.warn(
                "SymbioteInstaller: 安装失败: ${throwable.javaClass.simpleName}: ${throwable.message}"
            )
            throw throwable
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun extractZip(input: InputStream, root: File) {
        var entries = 0
        var total = 0L
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                require(entries <= MAX_ENTRIES) { "zip 条目过多" }
                val name = entry.name.replace('\\', '/')
                require(name.isNotBlank() && !name.startsWith("/")) { "非法路径: $name" }
                require(name.split('/').none { it == ".." }) { "非法路径: $name" }
                val file = File(root, name)
                require(
                    file.canonicalPath == root.canonicalPath ||
                        file.canonicalPath.startsWith(root.canonicalPath + File.separator)
                ) { "路径越界: $name" }
                if (entry.isDirectory) {
                    file.mkdirs()
                } else {
                    file.parentFile?.mkdirs()
                    file.outputStream().buffered().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var entryBytes = 0L
                        while (true) {
                            val read = zip.read(buffer)
                            if (read <= 0) break
                            entryBytes += read
                            total += read
                            require(entryBytes <= MAX_ENTRY_BYTES) { "单个文件过大: $name" }
                            require(total <= MAX_TOTAL_BYTES) { "zip 过大" }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
    }

    private fun findManifestDir(root: File): File? {
        if (File(root, "manifest.json").isFile) return root
        val dirs = root.listFiles()?.filter { it.isDirectory } ?: return null
        if (dirs.size != 1) return null
        return dirs.first().takeIf { File(it, "manifest.json").isFile }
    }
}
