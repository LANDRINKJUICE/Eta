package io.github.mangi.eta.agent.tool

import android.content.Context
import io.github.mangi.eta.agent.symbiote.SymbioteManifestReader
import io.github.mangi.eta.agent.symbiote.SymbioteStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * `symbiote` 工具：安装、卸载、启停与查询扩展。
 *
 * 这一层只负责索引与状态，不直接加载 dex；
 * 目标进程是否真正启用由模块侧的 SymbioteIndex 决定。
 */
internal class SymbioteTool(
    private val context: Context,
) {

    fun execute(args: JSONObject): JSONObject {
        val action = args.optString("action").takeIf { it.isNotBlank() }
            ?: return error("INVALID_ARGUMENT", "缺少 action")
        val packageName = args.optString("package").takeIf { it.isNotBlank() }
        if (packageName != null && !PACKAGE_PATTERN.matches(packageName)) {
            return error("INVALID_ARGUMENT", "package 名不合法: $packageName")
        }
        return when (action) {
            "list" -> list()
            "install" -> install(args)
            "remove" -> remove(args)
            "toggle" -> toggle(args)
            else -> error("INVALID_ARGUMENT", "未知 action: $action")
        }
    }

    private fun list(): JSONObject {
        val index = SymbioteStore.readIndex(context)
        val metas = SymbioteManifestReader.readAll(context)
        val enabledIds = index.entries.values.flatten().toSet()
        val array = JSONArray()
        metas.forEach { meta ->
            array.put(
                JSONObject()
                    .put("id", meta.id)
                    .put("name", meta.name)
                    .put("version", meta.version)
                    .put("engine", meta.engine)
                    .put("target", JSONArray(meta.target))
                    .put("enabled", meta.id in enabledIds)
            )
        }
        return JSONObject().put("symbiotes", array)
    }

    private fun install(args: JSONObject): JSONObject {
        val packageName = args.optString("package").takeIf { it.isNotBlank() }
            ?: return error("INVALID_ARGUMENT", "缺少 package")
        val id = args.optString("id").takeIf { it.isNotBlank() }
            ?: return error("INVALID_ARGUMENT", "缺少 id")
        val meta = SymbioteManifestReader.readAll(context).firstOrNull { it.id == id }
            ?: return error("NOT_FOUND", "manifest 不存在: $id")
        if (packageName !in meta.target) {
            return error("TARGET_MISMATCH", "$id 不支持 $packageName，支持: ${meta.target}")
        }
        SymbioteStore.add(context, packageName, id)
        return JSONObject().put("ok", true).put("id", id).put("target", packageName)
    }

    private fun remove(args: JSONObject): JSONObject {
        val packageName = args.optString("package").takeIf { it.isNotBlank() }
            ?: return error("INVALID_ARGUMENT", "缺少 package")
        val id = args.optString("id").takeIf { it.isNotBlank() }
            ?: return error("INVALID_ARGUMENT", "缺少 id")
        SymbioteStore.remove(context, packageName, id)
        return JSONObject().put("ok", true)
    }

    private fun toggle(args: JSONObject): JSONObject {
        val packageName = args.optString("package").takeIf { it.isNotBlank() }
            ?: return error("INVALID_ARGUMENT", "缺少 package")
        val id = args.optString("id").takeIf { it.isNotBlank() }
            ?: return error("INVALID_ARGUMENT", "缺少 id")
        val enabled = args.optBoolean("enabled", true)
        if (enabled) {
            val meta = SymbioteManifestReader.readAll(context).firstOrNull { it.id == id }
                ?: return error("NOT_FOUND", "manifest 不存在: $id")
            if (packageName !in meta.target) {
                return error("TARGET_MISMATCH", "$id 不支持 $packageName")
            }
            SymbioteStore.add(context, packageName, id)
        } else {
            SymbioteStore.remove(context, packageName, id)
        }
        return JSONObject().put("ok", true).put("enabled", enabled)
    }

    private fun error(code: String, message: String): JSONObject =
        JSONObject().put("error", JSONObject().put("code", code).put("message", message))

    companion object {
        private val PACKAGE_PATTERN = Regex("[a-zA-Z0-9._]+")
    }
}
