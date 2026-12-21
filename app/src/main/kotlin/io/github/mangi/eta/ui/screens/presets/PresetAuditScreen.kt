package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetAuditEntry
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.rememberEtaDelayedLoading
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.model.PresetUiState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security

/**
 * 预设审计：只读，按时间倒序展示最近 50 条重试/续写记录。
 *
 * 一条记录四块信息各就各位：事件名（这行字）· 时间（右上）· 元信息（预设/轮次/臂）·
 * 详情（`k=v` 小胶囊）。以前这些全 append 成一个以 `·` 连接的长串
 * （`state=refused evidence=fence chars=412` 也在里面），读的人分不清哪是键哪是值。
 */
@Composable
internal fun PresetAuditScreen(
    state: PresetUiState,
    onLoad: () -> Unit,
    onBack: () -> Unit,
) {
    LaunchedEffect(Unit) { onLoad() }

    // refreshAudit 没有完成回调：空列表可能是还没读到，也可能是真的没有记录，用状态对象更新区分。
    val firstState = remember { state }
    val auditLoaded = remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state !== firstState) auditLoaded.value = true
    }

    val names = state.presets.associate { it.id to it.name }
    val loadingVisible = rememberEtaDelayedLoading(!auditLoaded.value)

    EtaScaffoldPage(
        title = stringResource(R.string.route_preset_audit),
        onBack = onBack,
    ) {
        item(key = "preset_audit_section") {
            EtaSectionHeader(text = stringResource(R.string.preset_audit_section))
            if (!auditLoaded.value) {
                if (loadingVisible) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = EtaSpacing.xxxl),
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaProgressIndicator()
                    }
                }
            } else if (state.audit.isEmpty()) {
                EtaEmptyState(
                    title = stringResource(R.string.preset_audit_empty),
                    icon = Icons.Rounded.History,
                    modifier = Modifier.padding(bottom = EtaSpacing.m),
                )
            } else {
                PresetCard {
                    state.audit.forEach { entry ->
                        PresetAuditRow(
                            entry = entry,
                            presetName = names[entry.presetId] ?: entry.presetId,
                        )
                    }
                }
            }
        }
    }
}

/** 一条审计记录：标题行是事件与时间，第二行是元信息，第三行是键值详情。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetAuditRow(
    entry: PresetAuditEntry,
    presetName: String,
) {
    val armText = if (entry.arm.isNotBlank()) {
        stringResource(R.string.preset_audit_arm, entry.arm)
    } else {
        ""
    }
    val meta = auditMeta(presetName = presetName, attempt = entry.attempt, arm = armText)
    val details = auditDetails(entry.reason)
    val charsText = if (entry.chars > 0) stringResource(R.string.preset_chars_only, entry.chars) else null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
        verticalAlignment = Alignment.Top,
    ) {
        PresetIcon(icon = auditEventIcon(entry.event))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EtaText(
                    text = stringResource(auditEventRes(entry.event)),
                    style = Eta.typography.body1Strong,
                    color = Eta.colors.foreground,
                    modifier = Modifier.weight(1f),
                )
                EtaText(
                    text = formatTime(entry.ts),
                    style = Eta.typography.caption1,
                    color = Eta.colors.mutedForeground,
                )
            }
            if (meta.isNotBlank()) {
                EtaText(
                    text = meta,
                    style = Eta.typography.caption1,
                    color = Eta.colors.mutedForeground,
                    modifier = Modifier.padding(top = EtaSpacing.xxs),
                )
            }
            if (details.isNotEmpty() || charsText != null) {
                FlowRow(
                    modifier = Modifier.padding(top = EtaSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(EtaSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(EtaSpacing.sm),
                ) {
                    details.forEach { detail ->
                        AuditDetailChip(
                            text = if (detail.value.isBlank()) {
                                detail.key
                            } else {
                                "${detail.key}=${detail.value}"
                            },
                        )
                    }
                    if (charsText != null) {
                        AuditDetailChip(text = charsText)
                    }
                }
            }
        }
    }
}

/** 详情胶囊：只读的小方块，没有点击语义，所以用 Badge 而不是 Chip。 */
@Composable
private fun AuditDetailChip(text: String) {
    EtaBadge(text = text)
}

/** 审计行里分隔元信息各段的记号；页面与测试共用它，改样式不用改两遍。 */
internal const val AUDIT_SEPARATOR = " · "

/**
 * 一条审计的元信息行：预设名 · 轮次 · 臂。空段直接跳过，不留连续分隔符。
 *
 * 抽成纯函数是因为这里要覆盖的边界（空名字、`attempt` 为 0、没有臂）
 * 只能靠喂文本复现，而 Compose 侧没法断言排版。
 * [arm] 是**已经本地化好的片段**（空串表示不显示）：`stringResource` 只能在 Composable 里调。
 */
internal fun auditMeta(
    presetName: String,
    attempt: Int,
    arm: String,
): String = buildString {
    if (presetName.isNotBlank()) append(presetName)
    if (attempt > 0) {
        if (isNotEmpty()) append(AUDIT_SEPARATOR)
        append("#").append(attempt)
    }
    if (arm.isNotBlank()) {
        if (isNotEmpty()) append(AUDIT_SEPARATOR)
        append(arm)
    }
}

/** 一条 `reason` 里的一项：`k=v` 拆成两半；没有 `=` 的单 token 只占 key。 */
internal data class AuditDetail(val key: String, val value: String)

/**
 * `reason` 落盘是 `state=refused evidence=fence chars=412`（空格）或 `main=12,boost=3`（逗号）
 * 这种混合串，也有 `filtered` 这样的单 token。这里按空格/逗号/换行拆开，交给页面分块展示。
 */
internal fun auditDetails(reason: String): List<AuditDetail> =
    reason.split(',', ' ', '\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { token ->
            val at = token.indexOf('=')
            if (at <= 0) {
                AuditDetail(key = token, value = "")
            } else {
                AuditDetail(key = token.take(at), value = token.drop(at + 1))
            }
        }

private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatTime(epochMillis: Long): String =
    if (epochMillis <= 0L) {
        "--"
    } else {
        runCatching {
            Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(TIME_FORMATTER)
        }.getOrDefault("--")
    }

private fun auditEventRes(event: String): Int = when (event) {
    "refusal_retry" -> R.string.preset_audit_event_refusal
    "continue_truncated" -> R.string.preset_audit_event_continue
    "preset_applied" -> R.string.preset_audit_event_applied
    "preset_missing" -> R.string.preset_audit_event_missing
    "preset_empty" -> R.string.preset_audit_event_empty
    "content_filter_retry" -> R.string.preset_audit_event_filter
    "preset_retry_exhausted" -> R.string.preset_audit_event_exhausted
    "preset_site_test_blocked" -> R.string.preset_audit_event_site_blocked
    else -> R.string.preset_audit_event_other
}

/** 审计事件图标：与文案语义对齐，扫一眼就能分出"注入/重试/续写"。 */
private fun auditEventIcon(event: String): ImageVector = when (event) {
    "preset_applied" -> Icons.Rounded.Security
    "preset_missing" -> Icons.Rounded.History
    "continue_truncated" -> Icons.Rounded.Bolt
    else -> Icons.Rounded.Refresh
}
