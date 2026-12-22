package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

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
     * 一份出厂预设被下线时清理了它的磁盘内容。
     *
     * 退役发生在升级路径上，用户不会主动触发；没有这条记录，"我那份预设去哪了"在事后
     * 只能靠猜。改过的那份不清理也不记这条（它被当作自定义资产留着）。
     */
    const val EVENT_BUILTIN_RETIRED = "preset_builtin_retired"

    /**
     * 读取最近若干条审计，最新的排在最前（页面从上往下就是时间倒序）。
     *
     * 当前文件与轮转后的上一份一起读。坏行只跳过那一行，不整份放弃。
     *
     * 读写共用同一把锁：`record` 的轮转是"删旧轮转 + 改名"两步，不持锁去读会读到
     * 中间态（上一份没了、当前文件刚刚被移走），表现为诊断页忽然整页空掉。
     */
    fun recent(context: Context, limit: Int = 50): List<PresetAuditEntry> = synchronized(lock) {
        val dir = PresetStore.root(context)
        // 一份日志上限 1 MiB，两份最多上万行；原来全量 JSONObject 解析要好几秒，点开页面一直转圈。
        // merge 只取最近 limit 条：每份文件只留尾部最可能入选的 2 倍行数就够（时间相同的边界也覆盖）。
        val cap = (limit.coerceIn(1, MAX_ENTRIES) * 2).coerceAtMost(MAX_ENTRIES * 2)
        mergeRecent(
            older = readTailLines(File(dir, ROTATED_NAME), cap),
            current = readTailLines(File(dir, FILE_NAME), cap),
            limit = limit,
        )
    }

    /**
     * 合并两份 JSONL，按时间取最近 [limit] 条，最新在前。
     *
     * 抽成纯函数是因为这里要覆盖的边界（空文件、坏行、跨文件时间交错、超限截断）
     * 只能靠文本喂进来复现：读真文件那条路要 Android Context。
     * 仍然不碰文件系统；唯一的外部影响是坏行那一条节流日志（见 [parse]）。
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
     * 只读一份日志的尾部 [maxLines] 行，等价于原来的 `readLines().takeLast(maxLines)`。
     *
     * 文件上限 1 MiB，进诊断页时把整份读进内存再丢掉大头是白做功；这里从文件尾倒扫换行定位
     * 起点，只解码真正会参与 merge 的那几行。起点落在行首，UTF-8 多字节字符不会被切断。
     * 文件不存在是正常状态（还没写过）；存在却读不出来必须留痕，
     * 否则诊断页空着的样子跟"从没记录过"一模一样，排查时无从下手。
     */
    private fun readTailLines(file: File, maxLines: Int): List<String> {
        if (!file.isFile || maxLines <= 0) return emptyList()
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val fileLength = raf.length()
                if (fileLength == 0L) return@use emptyList()
                // 末尾的换行只是上一行的结束符，不占一行；倒扫前先跳过它。
                var end = fileLength
                raf.seek(end - 1)
                if (raf.read() == '\n'.code) end -= 1L
                if (end == 0L) return@use emptyList()

                var pos = end
                var found = 0
                while (pos > 0L && found < maxLines) {
                    pos -= 1L
                    raf.seek(pos)
                    if (raf.read() == '\n'.code) found += 1
                }
                // 找到第 maxLines 个换行 → 从它下一行开始；没找够 → 整个文件都要。
                val start = if (found >= maxLines) pos + 1L else 0L
                val buffer = ByteArray((end - start).toInt())
                raf.seek(start)
                raf.readFully(buffer)
                String(buffer, Charsets.UTF_8).lines()
            }
        }.getOrElse { throwable ->
            AndroidAgentLogger.warnThrottled("preset_audit_failed") {
                "Preset audit read failed: type=${throwable.safeLogType()}"
            }
            emptyList()
        }
    }

    private fun parse(line: String): PresetAuditEntry? {
        if (line.isBlank()) return null
        // 坏行只跳过那一行（半行写入/被外部截断），但跳过要计数留痕：
        // 静默跳过会让"审计丢了半段"看起来像"那段时间什么都没发生"。
        val json = runCatching { JSONObject(line) }.getOrElse {
            AndroidAgentLogger.warnThrottled("preset_audit_bad_line") {
                "Preset audit line dropped: reason=json chars=${line.length}"
            }
            return null
        }
        val event = json.optString("event").trim().takeIf { it.isNotEmpty() }
        if (event == null) {
            AndroidAgentLogger.warnThrottled("preset_audit_bad_line") {
                "Preset audit line dropped: reason=no_event"
            }
            return null
        }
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
        }.getOrElse { throwable ->
            // 序列化失败等于"这次审计没记"，静默的话诊断页看起来只是少了条记录。
            AndroidAgentLogger.warnThrottled("preset_audit_failed") {
                "Preset audit serialize failed: event=$event type=${throwable.safeLogType()}"
            }
            return
        }
        synchronized(lock) {
            runCatching {
                val dir = PresetStore.root(context)
                if (!dir.isDirectory) dir.mkdirs()
                val file = File(dir, FILE_NAME)
                if (file.isFile && file.length() >= MAX_BYTES) {
                    val rotated = File(dir, ROTATED_NAME)
                    // 轮转的两步都要看结果：删不掉旧的轮转文件，`renameTo` 会失败，
                    // 之后 append 继续往同一个文件写，它会无限增长而"只留上一份"的假设失效。
                    if (!rotated.delete() && rotated.isFile) {
                        AndroidAgentLogger.warnThrottled("preset_audit_rotate_failed") {
                            "Preset audit rotate failed: reason=delete type=${rotated.name}"
                        }
                    }
                    if (!file.renameTo(rotated)) {
                        AndroidAgentLogger.warnThrottled("preset_audit_rotate_failed") {
                            "Preset audit rotate failed: reason=rename bytes=${file.length()}"
                        }
                    }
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
