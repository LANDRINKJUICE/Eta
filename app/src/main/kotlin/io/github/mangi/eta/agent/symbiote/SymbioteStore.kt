package io.github.mangi.eta.agent.symbiote

import android.content.Context
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File

/**
 * Symbiote 本地索引的读写入口（Eta 主进程）。
 *
 * 索引文件位于 Eta 私有目录，目标应用进程无法直接读取；
 * 模块进程通过 libxposed remote preferences 获取同一份 JSON。
 * 两侧共用 [SymbioteIndex.parse] / [SymbioteIndex.toJson]。
 */
internal object SymbioteStore {
    private const val ROOT_DIR = "symbiotes"
    private const val INDEX_FILE = "$ROOT_DIR/index.json"

    fun readIndex(context: Context): SymbioteIndex {
        val file = File(context.filesDir, INDEX_FILE)
        if (!file.isFile) return SymbioteIndex()
        return SymbioteIndex.parse(runCatching { file.readText() }.getOrNull())
    }

    fun writeIndex(context: Context, index: SymbioteIndex) {
        val json = index.toJson()
        val file = File(context.filesDir, INDEX_FILE)
        val written = runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json)
        }
        if (written.isFailure) {
            AndroidAgentLogger.warn("SymbioteStore: 本地索引写入失败: ${written.exceptionOrNull()?.message}")
        }
        // 同步到 remote preferences，供模块进程在目标应用内读取。
        val service = EtaApp.serviceInstance
        if (service == null) {
            AndroidAgentLogger.warn("SymbioteStore: XposedService 未就绪，索引仅写入本地")
            return
        }
        runCatching {
            val prefs = service.getRemotePreferences(SymbioteIndex.REMOTE_GROUP)
            if (prefs == null) {
                AndroidAgentLogger.warn("SymbioteStore: getRemotePreferences 返回 null")
                return@runCatching
            }
            val committed = prefs.edit()
                .putString(SymbioteIndex.REMOTE_INDEX_KEY, json)
                .commit()
            if (!committed) {
                AndroidAgentLogger.warn("SymbioteStore: remote preferences commit 返回 false")
            }
        }.onFailure { throwable ->
            AndroidAgentLogger.warn("SymbioteStore: remote preferences 写入失败: ${throwable.message}")
        }
    }

    fun add(context: Context, packageName: String, symbioteId: String): SymbioteIndex {
        val current = readIndex(context)
        val ids = current.idsFor(packageName).toMutableList()
        if (!ids.contains(symbioteId)) ids += symbioteId
        // 确保 runtime 元信息存在，否则模块进程拿不到规则。
        val runtimes = if (current.runtimes.containsKey(symbioteId)) {
            current.runtimes
        } else {
            val meta = SymbioteManifestReader.readAll(context).firstOrNull { it.id == symbioteId }
            if (meta == null) current.runtimes
            else current.runtimes + (symbioteId to SymbioteRuntimeMeta.from(meta))
        }
        return current.withEntry(packageName, ids).withRuntimes(runtimes).also { writeIndex(context, it) }
    }

    fun syncRuntimes(context: Context): SymbioteIndex {
        val current = readIndex(context)
        val metas = SymbioteManifestReader.readAll(context)
        val runtimes = metas.associate { it.id to SymbioteRuntimeMeta.from(it) }
        val updated = current.withRuntimes(runtimes)
        writeIndex(context, updated)
        return updated
    }

    fun remove(context: Context, packageName: String, symbioteId: String): SymbioteIndex {
        val current = readIndex(context)
        val ids = current.idsFor(packageName).filterNot { it == symbioteId }
        val updated = if (ids.isEmpty()) {
            current.withoutEntry(packageName)
        } else {
            current.withEntry(packageName, ids)
        }
        writeIndex(context, updated)
        return updated
    }

    /** 卸载插件：删目录、清理所有包的 entry、移除 runtime。 */
    fun removePlugin(context: Context, symbioteId: String): SymbioteIndex {
        File(context.filesDir, "$ROOT_DIR/$symbioteId").deleteRecursively()
        val current = readIndex(context)
        val entries = current.entries
            .mapValues { (_, ids) -> ids.filterNot { it == symbioteId } }
            .filterValues { it.isNotEmpty() }
        val updated = current.copy(entries = entries, runtimes = current.runtimes - symbioteId)
        writeIndex(context, updated)
        return updated
    }
}
