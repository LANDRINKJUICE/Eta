package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetAuditEntry
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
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

    // 用状态里的显式 attempt 标志：空列表可能是还没读到，也可能是真的没有记录。
    // 旧代码靠 `state !== firstState` 判完成：state 是 data class，空列表 copy 后 equals 相同，
    // 不触发重组 → 永远转圈。
    val auditLoaded = state.auditLoadAttempted
    // 预设列表在本页停留期间不会变，但 state 每次审计回填都会 copy；
    // associate 若跟着每次重组重算，50 行各取一次名字前就先白建一张表。
    val names = remember(state.presets) { state.presets.associate { it.id to it.name } }
    val loadingVisible = rememberEtaDelayedLoading(!auditLoaded)

    EtaScaffoldPage(
        title = stringResource(R.string.route_preset_audit),
        onBack = onBack,
    ) {
        item(key = "preset_audit_section") {
            EtaSectionHeader(text = stringResource(R.string.preset_audit_section))
            if (!auditLoaded) {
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
            }
        }
        // 原来 50 行全塞在一个 item 的 PresetCard 里，首帧要一次性组合满 50 行 + 每行 FlowRow，
        // 低端机上明显掉帧（第二次进才因为组合缓存热了而顺）。改成逐行 lazy item 后只组合可视区。
        // 卡片观感靠每行自带表面维持：首行收上圆角、末行收下圆角，描边只画外轮廓，
        // 相邻行之间没有横线，拼起来和原来一整张 EtaCard 一致。
        if (auditLoaded && state.audit.isNotEmpty()) {
            itemsIndexed(state.audit, key = { index, _ -> "audit-$index" }) { index, entry ->
                PresetAuditRow(
                    entry = entry,
                    presetName = names[entry.presetId] ?: entry.presetId,
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .auditCardRowSurface(
                            isFirst = index == 0,
                            isLast = index == state.audit.lastIndex,
                            backgroundColor = Eta.colors.card,
                            borderColor = Eta.colors.border,
                            borderWidth = EtaDimens.border,
                        ),
                )
            }
            // PresetCard 原本在卡片外留 12dp 底边距；lazy 拆开后由末尾空行补上。
            item(key = "preset_audit_card_bottom") {
                Spacer(Modifier.height(EtaSpacing.m))
            }
        }
    }
}

/** 与 EtaShapes.large 的 10dp 同口径；EtaCard 没有单独暴露半径，这里只能按同一数值写。 */
private val AuditCardCorner = 10.dp

/**
 * 审计行自带的一张卡的表面：首行收上圆角、末行收下圆角，中间行方角。
 * 背景连成一片；描边只走外轮廓（左右竖边恒在，上/下边只在首/末行），所以行间没有分隔线。
 */
private fun Modifier.auditCardRowSurface(
    isFirst: Boolean,
    isLast: Boolean,
    backgroundColor: Color,
    borderColor: Color,
    borderWidth: Dp,
): Modifier = this.drawBehind {
    val stroke = borderWidth.toPx()
    val shape = RoundedCornerShape(
        topStart = if (isFirst) AuditCardCorner else 0.dp,
        topEnd = if (isFirst) AuditCardCorner else 0.dp,
        bottomStart = if (isLast) AuditCardCorner else 0.dp,
        bottomEnd = if (isLast) AuditCardCorner else 0.dp,
    )
    drawOutline(
        outline = shape.createOutline(size, layoutDirection, this),
        color = backgroundColor,
    )
    // EtaCard 的 border 往内缩半个描边宽，照做才能让描边不越出行边界。
    val inner = Size(size.width - stroke, size.height - stroke)
    val outline = auditRowBorderPath(
        size = inner,
        radius = AuditCardCorner.toPx() - stroke / 2f,
        top = isFirst,
        bottom = isLast,
    )
    translate(stroke / 2f, stroke / 2f) {
        drawPath(outline, borderColor, style = Stroke(width = stroke))
    }
}

/** 只含外轮廓的描边路径：左右两条竖边恒在，上/下边只在首/末行出现。 */
private fun auditRowBorderPath(
    size: Size,
    radius: Float,
    top: Boolean,
    bottom: Boolean,
): Path {
    val r = radius.coerceAtLeast(0f).coerceAtMost(size.minDimension / 2f)
    return Path().apply {
        moveTo(0f, if (top) r else 0f)
        if (top) {
            quadraticBezierTo(0f, 0f, r, 0f)
            lineTo(size.width - r, 0f)
            quadraticBezierTo(size.width, 0f, size.width, r)
        } else {
            // 下一笔要画右竖边，先从左上角"抬笔"过去，别画出一条斜线。
            moveTo(size.width, 0f)
        }
        lineTo(size.width, size.height - if (bottom) r else 0f)
        if (bottom) {
            quadraticBezierTo(size.width, size.height, size.width - r, size.height)
            lineTo(r, size.height)
            quadraticBezierTo(0f, size.height, 0f, size.height - r)
        } else {
            moveTo(0f, size.height)
        }
        lineTo(0f, if (top) r else 0f)
    }
}

/** 一条审计记录：标题行是事件与时间，第二行是元信息，第三行是键值详情。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetAuditRow(
    entry: PresetAuditEntry,
    presetName: String,
    modifier: Modifier = Modifier,
) {
    val armText = if (entry.arm.isNotBlank()) {
        stringResource(R.string.preset_audit_arm, entry.arm)
    } else {
        ""
    }
    // 纯字符串处理在每行每次重组时都会重跑；这些输入在一次读盘之间不变，记住结果。
    val meta = remember(presetName, entry.attempt, armText) {
        auditMeta(presetName = presetName, attempt = entry.attempt, arm = armText)
    }
    val details = remember(entry.reason) { auditDetails(entry.reason) }
    val timeText = remember(entry.ts) { formatTime(entry.ts) }
    val charsText = if (entry.chars > 0) stringResource(R.string.preset_chars_only, entry.chars) else null

    Row(
        modifier = modifier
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
                    text = timeText,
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
