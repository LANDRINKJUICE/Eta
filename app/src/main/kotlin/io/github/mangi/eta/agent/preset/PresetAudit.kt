package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import org.json.JSONObject
import java.io.File

/** 预设审计：一行一条 JSONL，超过 1 MiB 轮转一次，只保留上一份。 */
internal object PresetAudit {

    private const val FILE_NAME = "audit.jsonl"

    /** 轮转出去的上一份。读的时候必须连它一起读：只看当前文件时，一轮转诊断页就整页空掉。 */
    private const val ROTATED_NAME = "audit.1.jsonl"

    private const val MAX_BYTES = 1L * 1024 * 1024

    /** 一次最多返回多少条；调用方要的只是最近这些。 */
    private const val MAX_ENTRIES = 200

    private val lock = Any()

    /**
     * 策略文件读不出来。
     *
     * `PresetStore` 落日志时直接引用这个名字：同一件事在两处各写一份字符串，
     * 迟早有一处被改掉，按名字搜就只能搜到一半。
     */
    const val EVENT_POLICY_UNREADABLE = "preset_policy_unreadable"

    /**
     * 读取最近若干条审计，最新的排在最前（页面从上往下就是时间倒序）。
     *
     * 当前文件与轮转后的上一份一起读。坏行只跳过那一行，不整份放弃。
     */
    fun recent(context: Context, limit: Int = 50): List<PresetAuditEntry> {
        val dir = PresetStore.root(context)
        return mergeRecent(
            older = readLines(File(dir, ROTATED_NAME)),
            current = readLines(File(dir, FILE_NAME)),
            limit = limit,
        )
    }

    /**
     * 合并两份 JSONL，按时间取最近 [limit] 条，最新在前。
     *
     * 抽成纯函数是因为这里要覆盖的边界（空文件、坏行、跨文件时间交错、超限截断）
     * 只能靠文本喂进来复现：读真文件那条路要 Android Context。
     * 时间戳相同时保持"上一份在前"的入参顺序（`sortedBy` 是稳定排序），先后不随机。
     */
    internal fun mergeRecent(
        older: List<String>,
        current: List<String>,
        limit: Int,
    ): List<PresetAuditEntry> = (older + current)
        .mapNotNull(::parse)
        .sortedBy { it.ts }
        .takeLast(limit.coerceIn(1, MAX_ENTRIES))
        .asReversed()

    /**
     * 读一份日志的每一行。
     *
     * 文件不存在是正常状态（还没写过）；存在却读不出来必须留痕，
     * 否则诊断页空着的样子跟"从没记录过"一模一样，排查时无从下手。
     */
    private fun readLines(file: File): List<String> {
        if (!file.isFile) return emptyList()
        return runCatching { file.readLines() }.getOrElse { throwable ->
            AndroidAgentLogger.warnThrottled("preset_audit_failed") {
                "Preset audit read failed: type=${throwable.safeLogType()}"
            }
            emptyList()
        }
    }

    private fun parse(line: String): PresetAuditEntry? {
        if (line.isBlank()) return null
        val json = runCatching { JSONObject(line) }.getOrNull() ?: return null
        val event = json.optString("event").trim().takeIf { it.isNotEmpty() } ?: return null
        return PresetAuditEntry(
            ts = json.optLong("ts", 0L),
            event = event,
            presetId = json.optString("preset").orEmpty(),
            attempt = json.optInt("attempt", 0),
            reason = json.optString("reason").orEmpty(),
            arm = json.optString("arm").orEmpty(),
            // 落盘时写了这个字段，读的时候必须一起解析：写进去读不回来等于没写，
            // 而"到底注入了多少字"是排查注入效果时唯一的结构化数字（reason 里那串是给日志看的）。
            chars = json.optInt("chars", 0),
        )
    }

    fun record(
        context: Context,
        conversationId: String?,
        presetId: String,
        event: String,
        attempt: Int = 0,
        reason: String = "",
        chars: Int = 0,
        arm: String = "",
    ) {
        val payload = runCatching {
            JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("event", event)
                .put("conv", conversationId.orEmpty())
                .put("preset", presetId)
                .put("attempt", attempt)
                .put("reason", reason)
                .put("chars", chars)
                // 臂名跟着事件走，不再单发一条 preset_arm_switch：
                // 同一件事记两条会在轮转时把真记录挤掉，事后还得按时间对齐。
                .put("arm", arm)
                .toString()
        }.getOrNull() ?: return
        synchronized(lock) {
            runCatching {
                val dir = PresetStore.root(context)
                if (!dir.isDirectory) dir.mkdirs()
                val file = File(dir, FILE_NAME)
                if (file.isFile && file.length() >= MAX_BYTES) {
                    val rotated = File(dir, ROTATED_NAME)
                    rotated.delete()
                    file.renameTo(rotated)
                }
                file.appendText(payload + "\n")
            }.onFailure { throwable ->
                AndroidAgentLogger.warnThrottled("preset_audit_failed") {
                    "Preset audit failed: type=${throwable.safeLogType()}"
                }
            }
        }
    }
}

/** 一条审计记录；只读展示用。 */
internal data class PresetAuditEntry(
    val ts: Long,
    val event: String,
    val presetId: String,
    val attempt: Int,
    val reason: String,
    /** 这一次尝试用的臂（direct / structured / seed / format / minimal）；空串表示该事件不换臂。 */
    val arm: String = "",
    /** 本次实际注入的字符数（`preset_applied` 记正文+强化段，其余事件记交付字数）；0 表示该事件不记。 */
    val chars: Int = 0,
)
