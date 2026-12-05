package io.github.mangi.eta.agent.symbiote

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 读取本地 Symbiote 的 manifest.json。
 *
 * 目录约定：`filesDir/symbiotes/<id>/manifest.json`，
 * 同目录可放 icon.png 与 plugin.dex。这里只解析元信息，不加载代码。
 */
internal object SymbioteManifestReader {

    fun readAll(context: Context): List<SymbioteMeta> {
        val root = File(context.filesDir, ROOT_DIR)
        if (!root.isDirectory) return emptyList()
        val metas = root.listFiles()
            ?.asSequence()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.mapNotNull { readOne(it) }
            ?.toList()
            .orEmpty()
        // 重复 id 会让 Compose 的 key 冲突并崩溃，这里保留第一个并记录警告。
        val seen = mutableSetOf<String>()
        return metas
            .filter { meta ->
                if (seen.add(meta.id)) {
                    true
                } else {
                    AndroidAgentLogger.warn(
                        "SymbioteManifestReader: 重复 id=${meta.id}，已跳过 name=${meta.name}"
                    )
                    false
                }
            }
            .sortedBy { it.name.lowercase() }
    }

    fun readOne(directory: File): SymbioteMeta? {
        val manifest = File(directory, MANIFEST_FILE)
        if (!manifest.isFile) return null
        return runCatching {
            val json = JSONObject(manifest.readText())
            val id = json.optString("id").takeIf { it.isNotBlank() } ?: directory.name
            SymbioteMeta(
                id = id,
                name = json.optString("name", id),
                version = json.optString("version", "1.0.0"),
                iconPath = json.optString("icon")
                    .takeIf { it.isNotBlank() }
                    ?.let { File(directory, it).takeIf(File::isFile)?.absolutePath },
                target = json.optJSONArray("target").toStringList(),
                engine = json.optString("engine", SymbioteMeta.ENGINE_RULES),
                rules = json.optJSONArray("rules").toRules(),
                script = json.optString("script")
                    .takeIf { it.isNotBlank() }
                    ?.let { fileName -> File(directory, fileName).takeIf(File::isFile)?.readText() },
                description = json.optString("description"),
                author = json.optString("author"),
            )
        }.getOrNull()
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                optString(index).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
    }

    private fun JSONArray?.toRules(): List<HookRule> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                val item = optJSONObject(index) ?: continue
                HookRule.parse(item)?.let(::add)
            }
        }
    }

    private const val ROOT_DIR = "symbiotes"
    private const val MANIFEST_FILE = "manifest.json"
}
