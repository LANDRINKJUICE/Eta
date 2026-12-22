package io.github.mangi.eta.ui.components.chat
import io.github.mangi.eta.ui.app.EtaDismissProgressState
import top.yukonga.miuix.kmp.nav.gesture.PredictiveBackHandler
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.components.etaMotionMs
import io.github.mangi.eta.ui.design.components.etaPopoverSurface
import io.github.mangi.eta.ui.design.components.EtaPopupScrim
import io.github.mangi.eta.ui.design.components.rememberEtaMotionEnabled
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaRichText
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.TokenUsageUi
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 单轮回答底部的轻量性能统计胶囊：
 * 平时仅展示最关键的速度/首字读数，点击弹出锚定统计卡片（模型用时、工具用时、TTFT、TPS）。
 */
@Composable
internal fun TurnStatsPill(
    usage: TokenUsageUi,
    modifier: Modifier = Modifier,
) {
    if (!usage.hasPerformanceStats) return
    var open by remember { mutableStateOf(false) }
    val steps = (usage.stepCount ?: 1).coerceAtLeast(1)
    val llmMs = usage.llmMs ?: 0L
    val toolMs = usage.toolMs ?: 0L
    val ttftSteps = usage.ttftSteps ?: if (usage.ttftMs != null) 1 else 0
    val avgTtftMs = if (ttftSteps > 0 && usage.ttftMs != null) usage.ttftMs / ttftSteps else null
    val decodeTokens = usage.decodeTokens ?: usage.outputTokens
    val tps = if (usage.decodeMs != null && usage.decodeMs > 0L && decodeTokens != null && decodeTokens > 0) {
        decodeTokens.toDouble() / (usage.decodeMs.toDouble() / 1_000.0)
    } else {
        null
    }
    val speedText = tps?.let { "${formatTokensPerSecond(it)} tok/s" }
    val avgTtftText = avgTtftMs?.let { statDurationText(it) }
    val llmTimeText = if (llmMs > 0L) statDurationText(llmMs) else null
    val pillLabel = when {
        avgTtftText != null && speedText != null -> "$avgTtftText · $speedText"
        speedText != null -> speedText
        llmTimeText != null -> llmTimeText
        avgTtftText != null -> "TTFT $avgTtftText"
        else -> return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale = rememberEtaPressScale(pressed)
    val restingTint = Eta.colors.mutedForeground.copy(alpha = 0.78f)
    val activeBg = if (open) {
        Eta.colors.foreground.copy(alpha = 0.06f)
    } else {
        Color.Transparent
    }
    val pillContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .height(AnswerActionSize)
                .padding(horizontal = EtaSpacing.xxs * 7 / 2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 5 / 2),
        ) {
            EtaIcon(
                icon = ChatActionIcons.Gauge,
                contentDescription = null,
                modifier = Modifier.size(EtaSpacing.xxs * 7),
                tint = restingTint,
            )
            EtaText(
                text = pillLabel,
                style = Eta.typography.caption1.copy(
                    fontSize = Eta.typography.caption1.fontSize,
                    lineHeight = Eta.typography.code.lineHeight,
                    fontFeatureSettings = "tnum",
                ),
                color = restingTint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    val statsBody: @Composable ColumnScope.() -> Unit = {
        StatsSectionHeader(
            icon = ChatActionIcons.Gauge,
            title = stringResource(R.string.stats_session_title),
            value = formatTurnsAndSteps(turns = 1, steps = steps),
        )
        StatsSectionDivider()
        Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3)) {
            if (llmMs > 0L) {
                StatsDetailRow(
                    label = stringResource(R.string.stats_llm_time),
                    value = statDurationText(llmMs),
                )
            }
            if (toolMs > 0L) {
                StatsDetailRow(
                    label = stringResource(R.string.stats_tool_time),
                    value = statDurationText(toolMs),
                )
            }
            if (avgTtftMs != null && avgTtftMs > 0L) {
                StatsDetailRow(
                    label = stringResource(R.string.stats_avg_ttft),
                    value = statDurationText(avgTtftMs),
                )
            }
            if (speedText != null) {
                StatsDetailRow(
                    label = stringResource(R.string.stats_output_speed),
                    value = speedText,
                )
            }
        }
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier.clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = { open = !open },
            )
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(EtaSpacing.xxs * 4))
                    .background(activeBg, RoundedCornerShape(EtaSpacing.xxs * 4))
                    .graphicsLayer { scaleX = pressScale; scaleY = pressScale },
            ) {
                pillContent()
            }
        }

        ChatStatsPopoverPopup(
            onDismissRequest = { open = false },
            show = open,
            content = statsBody,
        )
    }
}

/**
 * 输入框右下角上下文圆环弹出的统计卡片：
 * 整合当前上下文窗口占用、会话累计 Token 明细（含缓存命中率）以及整场会话性能统计。
 */
@Composable
internal fun ContextUsageStatsPopoverPopup(
    usage: AgentContextUsageUi,
    summaryText: String,
    detailText: String,
    canCompact: Boolean,
    onCompact: () -> Unit,
    onDismissRequest: () -> Unit,
    show: Boolean = true,
    maxHeightPx: Int = 0,
) {
    val stats = usage.sessionStats
    val cacheHit = if (stats.promptTokens > 0 && stats.cachedTokens > 0) {
        formatCacheHitPercent(stats.cachedTokens, stats.promptTokens)
    } else {
        null
    }
    val avgTtftMs = if (stats.ttftSteps > 0) stats.ttftMs / stats.ttftSteps else null
    val sessionSpeed = if (stats.decodeMs > 0L && stats.decodeTokens > 0) {
        "${formatTokensPerSecond(stats.decodeTokens.toDouble() / (stats.decodeMs.toDouble() / 1_000.0))} tok/s"
    } else {
        null
    }

    val body: @Composable ColumnScope.() -> Unit = {
        StatsSectionHeader(
            icon = ChatActionIcons.Database,
            title = stringResource(if (stats.hasTokenUsage) R.string.stats_token_usage else R.string.ui_contextual_usage_d12810),
            value = if (stats.hasTokenUsage) "${formatExactTokenCount(stats.totalTokens)} tok" else null,
        )
        StatsSectionDivider()
        Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3)) {
            if (usage.contextTokens != null && usage.contextWindow != null && usage.contextWindow > 0) {
                StatsDetailRow(
                    label = stringResource(R.string.ui_contextual_usage_d12810),
                    value = summaryText.replace(" tokens · ", " · "),
                )
            } else {
                EtaText(
                    text = detailText,
                    style = Eta.typography.caption1.copy(
                        fontSize = Eta.typography.caption1.fontSize,
                        lineHeight = Eta.typography.code.lineHeight,
                    ),
                    color = Eta.colors.mutedForeground,
                )
            }
            if (stats.hasTokenUsage) {
                if (stats.promptTokens > 0 || stats.outputTokens > 0) {
                    if (cacheHit != null) {
                        StatsDetailRow(label = stringResource(R.string.stats_cache_hit), value = "$cacheHit%")
                    }
                    StatsDetailRow(
                        label = stringResource(R.string.stats_cache_miss),
                        value = "${formatExactTokenCount(stats.uncachedInputTokens)} tok",
                    )
                    if (stats.hasCacheWriteTokens || stats.cacheWriteTokens > 0) {
                        StatsDetailRow(
                            label = stringResource(R.string.stats_cache_write),
                            value = "${formatExactTokenCount(stats.cacheWriteTokens)} tok",
                        )
                    }
                    if (stats.cachedTokens > 0) {
                        StatsDetailRow(
                            label = stringResource(R.string.stats_cache_read),
                            value = "${formatExactTokenCount(stats.cachedTokens)} tok",
                        )
                    }
                    StatsOutputRow(
                        outputTokens = stats.outputTokens,
                        reasoningTokens = stats.reasoningTokens,
                    )
                }
                if (stats.compactionCount > 0) {
                    val lastIn = stats.lastCompactionPromptTokens ?: stats.compactionPromptTokens
                    val lastCached = stats.lastCompactionCachedTokens ?: stats.compactionCachedTokens
                    val lastHit = formatCacheHitPercent(lastCached, lastIn)
                    val label = when {
                        stats.compactionCount == 1 && stats.lastCompactionArchiveId.isNotBlank() ->
                            stringResource(R.string.stats_last_compaction_id, stats.lastCompactionArchiveId)
                        stats.compactionCount == 1 -> stringResource(R.string.stats_last_compaction)
                        else -> pluralStringResource(
                            R.plurals.stats_compaction_requests,
                            stats.compactionCount,
                            stats.compactionCount,
                        )
                    }
                    val lastHitLabel = lastHit?.let { stringResource(R.string.stats_hit_percent, it) }
                    val detailValue = buildString {
                        append("${formatExactTokenCount(lastIn)} tok")
                        lastHitLabel?.let { append(" · "); append(it) }
                    }
                    StatsDetailRow(label = label, value = detailValue)
                    if (stats.compactionCount > 1) {
                        StatsDetailRow(
                            label = stringResource(R.string.stats_compaction_total),
                            value = "${formatExactTokenCount(stats.compactionPromptTokens + stats.compactionOutputTokens)} tok",
                        )
                    }
                    stats.lastCompactionPaybackTurns?.let { paybackTurns ->
                        val paybackValue = if (stats.lastCompactionPaidBack) {
                            pluralStringResource(
                                R.plurals.stats_payback_done,
                                stats.lastCompactionTurnsAfter,
                                stats.lastCompactionTurnsAfter,
                            )
                        } else {
                            stringResource(
                                R.string.stats_payback_needed,
                                paybackTurns,
                                stats.lastCompactionTurnsAfter,
                            )
                        }
                        StatsDetailRow(label = stringResource(R.string.stats_compaction_payback), value = paybackValue)
                    }
                }
                if (stats.subagentCount > 0) {
                    val subLabel = if (stats.subagentCount == 1) {
                        stringResource(R.string.stats_subagent_single)
                    } else {
                        pluralStringResource(
                            R.plurals.stats_subagent_count,
                            stats.subagentCount,
                            stats.subagentCount,
                        )
                    }
                    val subHit = formatCacheHitPercent(stats.subagentCachedTokens, stats.subagentPromptTokens)
                    val subHitLabel = subHit?.let { stringResource(R.string.stats_hit_percent, it) }
                    val subValue = buildString {
                        append("${formatExactTokenCount(stats.subagentPromptTokens)} tok")
                        subHitLabel?.let { append(" · "); append(it) }
                    }
                    StatsDetailRow(label = subLabel, value = subValue)
                }
                if (stats.ttlOrPrefixMissTokens > 5_000) {
                    StatsDetailRow(
                        label = stringResource(R.string.stats_non_incremental_miss),
                        value = "${formatExactTokenCount(stats.ttlOrPrefixMissTokens)} tok",
                    )
                }
            }
        }

        if (stats.hasPerformanceStats) {
            Spacer(Modifier.height(EtaSpacing.xxs * 7))
            StatsSectionHeader(
                icon = ChatActionIcons.Gauge,
                title = stringResource(R.string.stats_session_title),
                value = formatTurnsAndSteps(turns = stats.turns, steps = stats.steps),
            )
            StatsSectionDivider()
            Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3)) {
                if (stats.llmMs > 0L) {
                    StatsDetailRow(
                        label = stringResource(R.string.stats_llm_time),
                        value = statDurationText(stats.llmMs),
                    )
                }
                if (stats.toolMs > 0L) {
                    StatsDetailRow(
                        label = stringResource(R.string.stats_tool_time),
                        value = statDurationText(stats.toolMs),
                    )
                }
                if (avgTtftMs != null && avgTtftMs > 0L) {
                    StatsDetailRow(
                        label = stringResource(R.string.stats_avg_ttft),
                        value = statDurationText(avgTtftMs),
                    )
                }
                if (sessionSpeed != null) {
                    StatsDetailRow(
                        label = stringResource(R.string.stats_output_speed),
                        value = sessionSpeed,
                    )
                }
            }
        }

        if (canCompact) {
            StatsSectionDivider()
            EtaButton(
                text = stringResource(R.string.context_compact_action),
                onClick = {
                    onDismissRequest()
                    onCompact()
                },
                variant = EtaButtonVariant.Outline,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
    ChatStatsPopoverPopup(
        onDismissRequest = onDismissRequest,
        show = show,
        content = body,
        maxHeightPx = maxHeightPx,
    )
}

/**
 * token 面板专用预测返回：挂到 `androidx.navigationevent` 的 entry-scoped dispatcher（miuix-nav 的
 * handlers 竞争模型：last-composed-enabled-first），而不是 androidx.activity 的旧 OnBackPressedDispatcher。
 * focusable=false 的 Popup 拿不到窗口级返回，宿主 composition 里只有 navigationevent handler 会被
 * miuix NavDisplay 认（打开的浮层先于导航消费 back）。
 */
@Composable
private fun rememberStatsPopoverPredictiveBackState(
    enabled: Boolean,
    onDismiss: () -> Unit,
    resetKey: Any?,
): EtaDismissProgressState {
    val motionEnabled = rememberEtaMotionEnabled()
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val state = remember { EtaDismissProgressState(progress) }
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(enabled, resetKey) { if (enabled) progress.snapTo(0f) }
    PredictiveBackHandler(
        enabled = enabled,
        onProgress = { events ->
            try {
                progress.snapTo(0f)
                events.collect { event -> progress.snapTo(event.progress.coerceIn(0f, 1f)) }
                if (progress.value < 1f) {
                    progress.animateTo(1f, tween(etaMotionMs(EtaMotion.closeMs), easing = EtaMotion.easeOut))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            }
        },
        onCommit = { currentOnDismiss() },
        onCancel = {
            scope.launch {
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = if (motionEnabled) EtaMotion.snappy() else tween(0),
                )
            }
        },
    )
    return state
}

@Composable
internal fun ChatStatsPopoverPopup(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
    show: Boolean = true,
    maxHeightPx: Int = 0,
) {
    val density = LocalDensity.current
    val positionProvider = remember(density) { StatsPopoverPositionProvider(density) }
    // shadcn `data-[side=bottom]:slide-in-from-top-2` = Tailwind spacing 2 = 8dp。
    val slideFromTopPx = with(density) { EtaSpacing.s.toPx() }
    // 关闭时保留组合把退出动画播完，否则点外部/返回会瞬间消失。
    var rendered by remember { mutableStateOf(show) }
    val progress = remember { Animatable(0f) }
    // shadcn Popover/PopoverContent：fade-in-0 + zoom-in-95 + slide-in-from-top-2，
    // tw-animate-css 默认 150ms / cubic-bezier(0.25,0.1,0.25,1)，退出反向同步。
    val openMs = etaMotionMs(EtaMotion.fast)
    val closeMs = etaMotionMs(EtaMotion.fast)
    LaunchedEffect(show, openMs, closeMs) {
        if (show) {
            rendered = true
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = openMs, easing = EtaMotion.cssEase),
            )
        } else if (rendered) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = closeMs, easing = EtaMotion.cssEase),
            )
            rendered = false
        }
    }
    // PredictiveBackHandler 必须无条件调用（不能放在 early return 后）：条件注册会改变
    // handler 顺序，导致预测返回不可预测/失效。focusable=false 的 Popup 没有自己的窗口
    // 返回分发器，这里注册到宿主 entry-scoped dispatcher，手势进度同时驱动遮罩与卡片。
    val predictiveBack = rememberStatsPopoverPredictiveBackState(
        enabled = show,
        onDismiss = onDismissRequest,
        resetKey = show,
    )
    if (!show && !rendered) return

    // 与菜单同一套：先铺一层随 progress 淡入的遮罩，再画气泡窗口。
    // 气泡 focusable=false 防止抢走 TextField 焦点（否则键盘收起、输入栏下落造成闪跳）。
    EtaPopupScrim(
        progress = { progress.value * (1f - predictiveBack.value()) },
        onDismiss = onDismissRequest,
    )
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        // 气泡不含输入框：focusable=false 才不会把 TextField 焦点（连同软键盘）抢走，
        // 否则 imePadding 收回、输入栏落下、anchorBounds 逐帧变化造成闪跳。
        // 外点关闭由 EtaPopupScrim / Popup.onDismissRequest 接管；返回由上面的
        // rememberStatsPopoverPredictiveBackState（miuix NavigationEvent handler）接管。
        properties = PopupProperties(focusable = false, dismissOnBackPress = false),
    ) {
        val cardModifier = Modifier
                .widthIn(min = EtaDimens.menuWidth, max = EtaDimens.dialogMaxWidth)
                .let { base ->
                    // 键盘顶起输入栏后圆环上方空间变窄：限高并滚动，让面板始终锚在圆环上方。
                    if (maxHeightPx > 0) {
                        base
                            .heightIn(max = with(density) { maxHeightPx.toDp() })
                            .verticalScroll(rememberScrollState())
                    } else {
                        base
                    }
                }
                .graphicsLayer {
                    // 手势期只在绘制期读 backProgress，不触发组合期重组。
                    val p = (progress.value * (1f - predictiveBack.value())).coerceIn(0f, 1f)
                    // 缩放原点落在触发它的按钮上（位置由定位器按锚点算），而不是固定角落。
                    val scale = 0.95f + 0.05f * p
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(positionProvider.anchorOriginX, positionProvider.anchorOriginY)
                    translationY = -(1f - p) * slideFromTopPx
                    alpha = p
                }
                // 阴影与裁切必须同形，否则圆角处会露出暗边。
                // popup 是独立 window，Haze 够不到：用半透明的 popover 透出底下内容，补出玻璃感。
                .etaPopoverSurface(
                    EtaShapes.large,
                    shadow = EtaDimens.dialogShadow,
                    background = Eta.colors.popover.copy(alpha = 0.93f),
                )

        Column(
            modifier = cardModifier.padding(horizontal = EtaSpacing.xxs * 8, vertical = EtaSpacing.xxs * 7),
            content = content,
        )
    }
}

@Composable
private fun StatsSectionHeader(
    icon: ImageVector,
    title: String,
    value: String?,
) {
    val primaryColor = Eta.colors.foreground
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            EtaIcon(
                icon = icon,
                contentDescription = null,
                modifier = Modifier.size(EtaSpacing.xxs * 7),
                tint = primaryColor,
            )
            Spacer(Modifier.width(EtaSpacing.xxs * 3))
            EtaText(
                text = title,
                style = Eta.typography.caption1.copy(
                    fontSize = Eta.typography.body1.fontSize,
                    lineHeight = Eta.typography.code.lineHeight,
                ),
                color = primaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(EtaSpacing.xxs * 8))
            EtaText(
                text = value,
                style = Eta.typography.caption1.copy(
                    fontSize = Eta.typography.body1.fontSize,
                    lineHeight = Eta.typography.code.lineHeight,
                    fontFeatureSettings = "tnum",
                ),
                color = primaryColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun StatsSectionDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = EtaSpacing.xxs * 4, bottom = EtaSpacing.xxs * 5)
            .height(EtaDimens.border / 2f)
            .background(Eta.colors.borderSubtle),
    )
}

@Composable
private fun StatsDetailRow(
    label: String,
    value: String,
) {
    val labelColor = Eta.colors.mutedForeground
    val valueColor = Eta.colors.foreground.copy(alpha = 0.82f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        EtaText(
            text = label,
            style = Eta.typography.caption1.copy(
                fontSize = Eta.typography.caption1.fontSize,
                lineHeight = Eta.typography.code.lineHeight,
            ),
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(EtaSpacing.xxs * 8))
        EtaText(
            text = value,
            style = Eta.typography.caption1.copy(
                fontSize = Eta.typography.caption1.fontSize,
                lineHeight = Eta.typography.code.lineHeight,
                fontFeatureSettings = "tnum",
            ),
            color = valueColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatsOutputRow(
    outputTokens: Int,
    reasoningTokens: Int,
) {
    val labelColor = Eta.colors.mutedForeground
    val valueColor = Eta.colors.foreground.copy(alpha = 0.82f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        EtaText(
            text = stringResource(R.string.stats_output),
            style = Eta.typography.caption1.copy(
                fontSize = Eta.typography.caption1.fontSize,
                lineHeight = Eta.typography.code.lineHeight,
            ),
            color = labelColor,
        )
        Spacer(Modifier.width(EtaSpacing.xxs * 8))
        val reasoningSuffix = if (reasoningTokens > 0) {
            stringResource(R.string.stats_output_reasoning_suffix, formatExactTokenCount(reasoningTokens))
        } else {
            null
        }
        val text = buildAnnotatedString {
            withStyle(SpanStyle(color = valueColor)) {
                append("${formatExactTokenCount(outputTokens)} tok")
            }
            if (reasoningSuffix != null) {
                withStyle(SpanStyle(color = labelColor)) {
                    append(reasoningSuffix)
                }
            }
        }
        EtaRichText(
            text = text,
            style = Eta.typography.caption1.copy(
                fontSize = Eta.typography.caption1.fontSize,
                lineHeight = Eta.typography.code.lineHeight,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
        )
    }
}

internal fun statsPopoverMarginPx(density: Density): Int =
    with(density) { (EtaSpacing.xxs * 6).roundToPx() }

internal fun statsPopoverVerticalGapPx(density: Density): Int =
    with(density) { (EtaSpacing.xxs * 4).roundToPx() }

/** 圆环上方留给统计浮层的最大高度：不超过它，浮层就不会在键盘弹起时 flip 或夹到屏幕顶。 */
internal fun statsPopoverMaxHeightAboveAnchorPx(
    anchorTopPx: Int,
    marginPx: Int,
    verticalGapPx: Int,
): Int = (anchorTopPx - marginPx - verticalGapPx).coerceAtLeast(0)

internal data class StatsPopoverPlacement(
    val offset: IntOffset,
    val anchorOriginX: Float,
    val anchorOriginY: Float,
)

internal fun calculateStatsPopoverPlacement(
    anchorBounds: IntRect,
    windowSize: IntSize,
    layoutDirection: LayoutDirection,
    popupContentSize: IntSize,
    marginPx: Int,
    verticalGapPx: Int,
): StatsPopoverPlacement {
    val minX = marginPx
    val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(minX)
    val preferredX = if (layoutDirection == LayoutDirection.Rtl) {
        anchorBounds.right - popupContentSize.width
    } else {
        anchorBounds.left
    }
    val x = preferredX.coerceIn(minX, maxX)

    val aboveY = anchorBounds.top - popupContentSize.height - verticalGapPx
    val belowY = anchorBounds.bottom + verticalGapPx
    val maxY = (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
    val y = when {
        aboveY >= marginPx -> aboveY
        belowY <= maxY -> belowY
        else -> aboveY.coerceAtLeast(marginPx)
    }
    val originX = if (popupContentSize.width > 0 && popupContentSize.height > 0) {
        (((anchorBounds.left + anchorBounds.right) / 2f - x) / popupContentSize.width).coerceIn(0f, 1f)
    } else {
        0.5f
    }
    val originY = if (popupContentSize.width > 0 && popupContentSize.height > 0) {
        (((anchorBounds.top + anchorBounds.bottom) / 2f - y) / popupContentSize.height).coerceIn(0f, 1f)
    } else {
        1f
    }
    return StatsPopoverPlacement(IntOffset(x, y), originX, originY)
}

private class StatsPopoverPositionProvider(
    density: Density,
) : PopupPositionProvider {
    private val marginPx = statsPopoverMarginPx(density)
    private val verticalGapPx = statsPopoverVerticalGapPx(density)

    /** 锚点中心在气泡里的相对坐标：缩放原点落在触发它的按钮上。 */
    var anchorOriginX = 0.5f
        private set
    var anchorOriginY = 1f
        private set

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val placement = calculateStatsPopoverPlacement(
            anchorBounds = anchorBounds,
            windowSize = windowSize,
            layoutDirection = layoutDirection,
            popupContentSize = popupContentSize,
            marginPx = marginPx,
            verticalGapPx = verticalGapPx,
        )
        anchorOriginX = placement.anchorOriginX
        anchorOriginY = placement.anchorOriginY
        return placement.offset
    }
}

@Composable
private fun formatTurnsAndSteps(turns: Int, steps: Int): String {
    val turnsText = pluralStringResource(R.plurals.stats_turns_count, turns, turns)
    val stepsText = pluralStringResource(R.plurals.stats_steps_count, steps, steps)
    return stringResource(R.string.stats_turns_steps_join, turnsText, stepsText)
}

@Composable
private fun statDurationText(ms: Long): String {
    val clampedMs = ms.coerceAtLeast(0L)
    val seconds = clampedMs / 1_000.0
    if (seconds < 60.0) {
        val tenths = (seconds * 10.0).roundToLong()
        val whole = tenths / 10L
        val decimal = tenths % 10L
        val secValue = if (decimal == 0L) whole.toString() else "$whole.$decimal"
        return stringResource(R.string.stats_duration_seconds, secValue)
    }
    val totalSeconds = seconds.roundToLong()
    val minutes = totalSeconds / 60L
    val remSeconds = totalSeconds % 60L
    return stringResource(R.string.stats_duration_min_sec, minutes, remSeconds)
}

internal fun formatStatDuration(ms: Long): String {
    val clampedMs = ms.coerceAtLeast(0L)
    val seconds = clampedMs / 1_000.0
    if (seconds < 60.0) {
        val tenths = (seconds * 10.0).roundToLong()
        val whole = tenths / 10L
        val decimal = tenths % 10L
        val secValue = if (decimal == 0L) whole.toString() else "$whole.$decimal"
        return AppStrings.get(R.string.stats_duration_seconds, "%1\$s秒", secValue)
    }
    val totalSeconds = seconds.roundToLong()
    val minutes = totalSeconds / 60L
    val remSeconds = totalSeconds % 60L
    return AppStrings.get(R.string.stats_duration_min_sec, "%1\$d分%2\$d秒", minutes, remSeconds)
}

internal fun formatTokensPerSecond(tps: Double): String {
    val clamped = tps.coerceAtLeast(0.0)
    if (clamped >= 10.0) {
        return clamped.roundToInt().toString()
    }
    val tenths = (clamped * 10.0).roundToInt()
    val whole = tenths / 10
    val decimal = tenths % 10
    return if (decimal == 0) whole.toString() else "$whole.$decimal"
}

internal fun formatExactTokenCount(tokens: Int, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getIntegerInstance(locale).format(tokens.coerceAtLeast(0))

internal fun formatCacheHitPercent(cachedTokens: Int, promptTokens: Int): String? {
    if (promptTokens <= 0 || cachedTokens < 0) return null
    if (cachedTokens >= promptTokens) return "100"
    val ratio = cachedTokens.toDouble() / promptTokens.toDouble() * 100.0
    val rounded = ratio.roundToInt()
    if (rounded < 100) return rounded.toString()
    val oneDecimal = (ratio * 10.0).toInt() / 10.0
    return if (oneDecimal < 100.0) "%.1f".format(Locale.US, oneDecimal) else "99.9"
}
