package io.github.mangi.eta.agent.preset

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 一条历史快照；只读展示与回滚用。 */
internal data class PresetVersion(
    val ts: Long,
    val name: String,
    val main: String,
    val boost: String,
    val policy: PresetPolicy,
    val arms: List<String>,
    val frame: PresetFrame,
) {
    val chars: Int get() = main.length + boost.length
}

/**
 * 预设编辑历史：每次保存前把"旧版本"快照存下来，最多 20 条。
 *
 * 为什么记旧版本而不是新版本：用户改坏了想回滚，要的是"改之前那一版"。
 * 恢复历史时会把"当前版本"再记一条，所以回滚本身也可撤销。
 */
internal object PresetHistory {

    private const val SUFFIX = ".history.json"
    private const val MAX_VERSIONS = 20
    private val lock = Any()

    private fun file(context: Context, id: String): File = File(PresetStore.root(context), id + SUFFIX)

    fun list(context: Context, id: String): List<PresetVersion> = synchronized(lock) {
        val target = file(context, id)
        if (!target.isFile) return emptyList()
        val raw = runCatching { target.readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                add(
                    PresetVersion(
                        ts = item.optLong("ts", 0L),
                        name = item.optString("name"),
                        main = item.optString("main"),
                        boost = item.optString("boost"),
                        policy = PresetStore.policyFromJson(item.optJSONObject("policy") ?: JSONObject()),
                        arms = item.optJSONArray("arms")?.let { arms ->
                            (0 until minOf(arms.length(), PresetStore.ARM_COUNT)).map { arms.optString(it) }
                        }.orEmpty(),
                        frame = item.optJSONObject("frame")?.let { raw ->
                            PresetFrame(
                                envelope = raw.optString("envelope"),
                                tail = raw.optString("tail"),
                                assertion = raw.optString("assertion"),
                                opening = raw.optString("opening"),
                            )
                        } ?: PresetFrame.DEFAULT,
                    ),
                )
            }
        }
    }

    /** 记录一版；同一内容连续保存不重复记。 */
    fun record(context: Context, id: String, version: PresetVersion) {
        synchronized(lock) {
            val existing = list(context, id)
            val latest = existing.firstOrNull()
            if (latest != null &&
                // 名字也要比：只改名的保存如果被当成"内容没变"跳过，
                // 用户就再也回滚不到上一个名字。
                latest.name == version.name &&
                latest.main == version.main &&
                latest.boost == version.boost &&
                latest.policy == version.policy &&
                latest.arms == version.arms &&
                latest.frame == version.frame
            ) {
                return
            }
            val next = (listOf(version) + existing).take(MAX_VERSIONS)
            val array = JSONArray()
            next.forEach { item ->
                array.put(
                    JSONObject()
                        .put("ts", item.ts)
                        .put("name", item.name)
                        .put("main", item.main)
                        .put("boost", item.boost)
                        .put("policy", PresetStore.policyToJson(item.policy))
                        .put("arms", JSONArray(item.arms))
                        .put("frame", PresetStore.frameToJson(item.frame)),
                )
            }
            runCatching { PresetStore.writeText(file(context, id), array.toString()) }
        }
    }

    /** 删除预设时一并清理。 */
    fun clear(context: Context, id: String) {
        synchronized(lock) { file(context, id).delete() }
    }
}
