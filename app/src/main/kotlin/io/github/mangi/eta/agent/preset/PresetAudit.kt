package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import org.json.JSONObject
import java.io.File

/** 预设审计：一行一条 JSONL，超过 1 MiB 轮转一次，只保留上一份。 */
internal object PresetAudit {

    private const val FILE_NAME = "audit.jsonl"
    private const val MAX_BYTES = 1L * 1024 * 1024
    private val lock = Any()

    /** 读取最近若干条审计；坏行直接跳过，不让日志影响页面。 */
    fun recent(context: Context, limit: Int = 50): List<PresetAuditEntry> {
        val file = File(PresetStore.root(context), FILE_NAME)
        if (!file.isFile) return emptyList()
        val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
        return lines.asReversed()
            .asSequence()
            .mapNotNull(::parse)
            .take(limit.coerceIn(1, 200))
            .toList()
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
                .toString()
        }.getOrNull() ?: return
        synchronized(lock) {
            runCatching {
                val dir = PresetStore.root(context)
                if (!dir.isDirectory) dir.mkdirs()
                val file = File(dir, FILE_NAME)
                if (file.isFile && file.length() >= MAX_BYTES) {
                    val rotated = File(dir, "audit.1.jsonl")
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
)
