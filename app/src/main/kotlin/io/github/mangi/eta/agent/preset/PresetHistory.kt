package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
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
 *
 * 历史是**附加能力**：它失败不能挡住保存，但失败必须留痕且不能吃掉已有快照——
 * 见 [record] 里对坏文件的备份处置。
 */
internal object PresetHistory {

    private const val SUFFIX = ".history.json"

    /** 坏历史文件的留证后缀；与 `PresetStore` 的 `.bad` 同一约定。 */
    private const val BAD_SUFFIX = ".bad"

    /**
     * 保留几版快照。
     *
     * `AgentPresetToolCatalog.HISTORY_LIMIT_MAX` 是同一个数（工具 schema 里 `limit` 的 upper bound）：
     * 那边没有引用这里，是因为依赖方向反过来（catalog 依赖 preset）——**改这个数要同步改那边**，
     * 否则工具会告诉模型"最多 20 条"而实际存的是另一个数。
     */
    private const val MAX_VERSIONS = 20
    private val lock = Any()

    /**
     * 写历史失败的事件名。
     *
     * 与 [PresetStore] 共用（那边"保存 / 恢复前记快照"失败时写的是同一条）：
     * 同一件事在两处各写一份字符串，迟早有一处被改掉，按名字搜就只能搜到一半。
     */
    const val EVENT_WRITE_FAILED = "preset_history_failed"

    private fun file(context: Context, id: String): File = File(PresetStore.root(context), id + SUFFIX)

    /**
     * 读文件的结果。
     *
     * 为什么要把"没有"和"读坏"分开：`record` 拿到坏文件时必须先备份再写，
     * 否则一次"保存"就会把最多 20 版旧历史整份冲掉——而回滚正是这个功能的唯一用途。
     */
    private sealed interface Loaded {
        data object Absent : Loaded
        data class Ok(val versions: List<PresetVersion>) : Loaded
        data object Corrupt : Loaded
    }

    private fun load(context: Context, id: String): Loaded {
        val target = file(context, id)
        if (!target.isFile) return Loaded.Absent
        val raw = runCatching { target.readText() }.getOrElse { throwable ->
            AndroidAgentLogger.warnThrottled("preset_history_unreadable") {
                "Preset history read failed: id=$id type=${throwable.safeLogType()}"
            }
            return Loaded.Corrupt
        }
        if (raw.isBlank()) {
            // 空白历史不是"没历史"，是被截断过：归到坏文件，让 record 先备份再写。
            AndroidAgentLogger.warnThrottled("preset_history_unreadable") {
                "Preset history blank: id=$id"
            }
            return Loaded.Corrupt
        }
        val array = runCatching { JSONArray(raw) }.getOrElse {
            AndroidAgentLogger.warnThrottled("preset_history_unreadable") {
                "Preset history parse failed: id=$id chars=${raw.length}"
            }
            return Loaded.Corrupt
        }
        return Loaded.Ok(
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
            },
        )
    }

    /**
     * 读历史。
     *
     * 读坏时返回空表（调用方只做展示，不该因此崩），但 `load` 已经留过
     * `preset_history_unreadable`：界面上的"没有历史"与"历史坏了"在日志里能分开。
     */
    fun list(context: Context, id: String): List<PresetVersion> = synchronized(lock) {
        when (val loaded = load(context, id)) {
            is Loaded.Ok -> loaded.versions
            Loaded.Absent -> emptyList()
            Loaded.Corrupt -> emptyList()
        }
    }

    /** 记录一版；同一内容连续保存不重复记。 */
    fun record(context: Context, id: String, version: PresetVersion) {
        synchronized(lock) {
            val loaded = load(context, id)
            val existing = (loaded as? Loaded.Ok)?.versions.orEmpty()
            // 坏历史先备份再写：不备份的话下面这一写就把最多 20 版旧快照永久冲掉。
            if (loaded is Loaded.Corrupt) backup(context, id)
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
                .onFailure { throwable ->
                    // 写失败 = 这一版回滚不回去。不挡保存，但必须能从日志看出"历史掉了"，
                    // 否则用户发现回滚列表少了版本时，会以为是自己记错。
                    AndroidAgentLogger.warnThrottled(EVENT_WRITE_FAILED) {
                        "Preset history write failed: id=$id type=${throwable.safeLogType()}"
                    }
                }
        }
    }

    /**
     * 把读坏的历史文件改名留证。
     *
     * 交给系统的时间戳不参与命名（同一 id 只会有一份 `.bad`）：多份坏文件堆在
     * preset 目录里会被 `existingIds` 之外的清理逻辑忽略，反而更难找。
     */
    private fun backup(context: Context, id: String) {
        val target = file(context, id)
        val backup = File(PresetStore.root(context), id + SUFFIX + BAD_SUFFIX)
        val ok = runCatching {
            backup.delete()
            target.renameTo(backup)
        }.getOrDefault(false)
        if (!ok && target.isFile) {
            // 备份失败意味着接着的写入会把坏文件覆盖掉：这是唯一一条会真正丢数据的路径，
            // 必须报出来（连 throwable 一起，改名失败通常是权限或文件被占用）。
            AndroidAgentLogger.warnThrottled("preset_history_backup_failed") {
                "Preset history backup failed: id=$id"
            }
        }
    }

    /**
     * 删除预设时一并清理。
     *
     * 删不掉要留痕：残留的历史会在同名 id 被重新导入时直接接上旧快照，
     * 用户看到的是"新预设带着别人的历史"。
     */
    fun clear(context: Context, id: String) {
        synchronized(lock) {
            val target = file(context, id)
            // 本来就没有历史 = 目标状态已达成，不算失败。
            if (!target.isFile) return
            if (target.delete()) return
            if (target.isFile) {
                AndroidAgentLogger.warnThrottled("preset_history_clear_failed") {
                    "Preset history delete failed: id=$id"
                }
            }
        }
    }
}
