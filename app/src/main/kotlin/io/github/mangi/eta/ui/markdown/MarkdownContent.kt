package io.github.mangi.eta.ui.markdown

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Report
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.components.StatusWarning
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import kotlinx.coroutines.delay

/**
 * 绘制一份已解析的 [MarkdownDocument]。
 *
 * 每个块以源码偏移作为组合 key；未变化的块是同一个实例，组合期直接跳过。传入
 * [reveal] 时文本块接入逐字显现：排版仍然一次完成，帧间推进只让绘制失效。
 */
@Composable
internal fun MarkdownContent(
    document: MarkdownDocument,
    style: MarkdownStyle,
    modifier: Modifier = Modifier,
    reveal: SmoothTextRevealCoordinator? = null,
) {
    val scope = remember(style, reveal) { MarkdownRenderScope(style, reveal) }
    MarkdownBlockColumn(blocks = document.blocks, scope = scope, compact = false, modifier = modifier)
}

/**
 * 面向独立滚动视口（如长篇 MEMORY.md 预览）的按需虚拟化 Markdown 视图。
 *
 * 将顶层块与顶层列表项拆分为 LazyColumn 条目，使数十 KiB 的长文档首帧只组合与测量当前视口内的少量节点，
 * 避免页面进入动画期间一次性排版整篇文档造成主线程掉帧。
 */
@Composable
internal fun LazyMarkdownContent(
    document: MarkdownDocument,
    style: MarkdownStyle,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(EtaDimens.zero),
    overscrollEffect: OverscrollEffect? = null,
) {
    val scope = remember(style) { MarkdownRenderScope(style, reveal = null) }
    val density = LocalDensity.current
    val answer = style.tone == MarkdownTone.Answer
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        overscrollEffect = overscrollEffect,
    ) {
        document.blocks.forEachIndexed { blockIndex, block ->
            val previous = document.blocks.getOrNull(blockIndex - 1)
            val blockGapSp = markdownBlockGap(previous, block, style.tone)
            if (block is MarkdownList && block.items.isNotEmpty()) {
                val markerWidth = listMarkerWidth(block)
                block.items.forEachIndexed { itemIndex, listItem ->
                    val prevItem = block.items.getOrNull(itemIndex - 1)
                    item(key = (block.offset.toLong() shl 32) or (listItem.offset.toLong() and 0xFFFFFFFFL)) {
                        if (itemIndex == 0) {
                            if (blockGapSp.value > 0f) {
                                Spacer(Modifier.height(with(density) { blockGapSp.toDp() }))
                            }
                        } else if (prevItem != null) {
                            Spacer(Modifier.height(listItemGap(prevItem, listItem, block.loose, answer)))
                        }
                        MarkdownListItemRow(
                            item = listItem,
                            ordered = block.ordered,
                            loose = block.loose,
                            depth = 0,
                            markerWidth = markerWidth,
                            scope = scope,
                        )
                    }
                }
            } else {
                item(key = block.offset) {
                    if (blockGapSp.value > 0f) {
                        Spacer(Modifier.height(with(density) { blockGapSp.toDp() }))
                    }
                    MarkdownBlockView(block, scope)
                }
            }
        }
    }
}

@Immutable
private class MarkdownRenderScope(
    val style: MarkdownStyle,
    val reveal: SmoothTextRevealCoordinator?,
    val inQuote: Boolean = false,
) {
    fun quoted() = MarkdownRenderScope(style.quoted(), reveal, inQuote = true)
}

/** 嵌套列表的层级只影响 marker 字形，用 CompositionLocal 传递，块组件不必逐层转发。 */
private val LocalListDepth = compositionLocalOf { 0 }

@Composable
private fun MarkdownBlockColumn(
    blocks: List<MarkdownBlock>,
    scope: MarkdownRenderScope,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    Column(modifier) {
        blocks.forEachIndexed { index, block ->
            key(block.offset) {
                val previous = blocks.getOrNull(index - 1)
                val gap = if (compact) {
                    markdownCompactGap(previous, block, scope.style.tone)
                } else {
                    markdownBlockGap(previous, block, scope.style.tone)
                }
                if (gap.value > 0f) Spacer(Modifier.height(with(density) { gap.toDp() }))
                MarkdownBlockView(block, scope)
            }
        }
    }
}

@Composable
private fun MarkdownBlockView(block: MarkdownBlock, scope: MarkdownRenderScope) {
    when (block) {
        is MarkdownParagraph -> MarkdownText(block, scope.style.body, scope)
        is MarkdownHeading -> MarkdownText(
            block = block,
            style = scope.style.heading(block.level),
            scope = scope,
            modifier = Modifier.semantics { heading() },
        )
        is MarkdownCode -> MarkdownCodeBlock(block, scope)
        is MarkdownMath -> MarkdownDisplayMathBlock(
            block = block,
            style = scope.style,
            inQuote = scope.inQuote,
            reveal = scope.reveal,
        )
        is MarkdownQuote -> MarkdownQuoteBlock(block, scope)
        is MarkdownAlert -> MarkdownAlertBlock(block, scope)
        is MarkdownList -> MarkdownListBlock(block, scope)
        is MarkdownTable -> MarkdownTableBlock(block, scope)
        is MarkdownTableCell -> MarkdownText(
            block = block,
            style = scope.style.table,
            scope = scope,
            maxInlineMathWidth = TableMaxColumnWidth - EtaSpacing.xxl,
        )
        is MarkdownRule -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = EtaSpacing.xxs)
                .height(EtaDimens.border / 2)
                .background(scope.style.ruleColor),
        )
    }
}

@Composable
private fun MarkdownText(
    block: MarkdownTextBlock,
    style: TextStyle,
    scope: MarkdownRenderScope,
    modifier: Modifier = Modifier,
    softWrap: Boolean = true,
    maxInlineMathWidth: Dp? = null,
) {
    val inlineContent = if (block.inlineMath.isEmpty()) {
        emptyMap()
    } else {
        rememberInlineMathContentMap(
            text = block.text,
            specs = block.inlineMath,
            textStyle = style,
            fallbackColor = scope.style.textColor,
            maxInlineWidthDp = maxInlineMathWidth,
        )
    }
    val reveal = scope.reveal
    // 空单元格没有可显现的文字，也不占用显现协调器的 key。
    if (reveal == null || block.text.isEmpty()) {
        BasicText(
            text = block.text,
            style = style,
            softWrap = softWrap,
            inlineContent = inlineContent,
            modifier = modifier,
        )
        return
    }
    val revealState = rememberSmoothTextRevealState(block.revealKey, reveal)
    val atomicSpans = if (block.inlineMath.isEmpty()) {
        emptyList()
    } else {
        remember(block.inlineMath) {
            block.inlineMath.map { RevealAtomicSpan(it.rangeStart, it.rangeEnd) }
        }
    }
    // 显现裁剪按字素边界逐帧变化，关闭像素对齐可避免裁剪边缘抖动。
    val animatedStyle = remember(style) { style.copy(textMotion = TextMotion.Animated) }
    BasicText(
        text = block.text,
        style = animatedStyle,
        softWrap = softWrap,
        inlineContent = inlineContent,
        modifier = modifier.smoothTextReveal(revealState),
        onTextLayout = { layout -> revealState.onTextLayout(block.text.text, layout, atomicSpans) },
    )
}

// ── 代码块 ──────────────────────────────────────────────────────────────

@Composable
private fun MarkdownCodeBlock(block: MarkdownCode, scope: MarkdownRenderScope) {
    val style = scope.style
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(EtaShapes.large)
            .background(style.codeBackground)
            .border(EtaDimens.border, Eta.colors.borderSubtle, EtaShapes.large),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = EtaSpacing.xxxl + EtaSpacing.xs)
                .background(style.codeHeaderBackground)
                .padding(start = EtaSpacing.m + EtaSpacing.xxs, end = EtaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaText(
                text = block.language ?: stringResource(R.string.markdown_code_block),
                style = if (block.language != null) {
                    Eta.typography.code.copy(fontSize = Eta.typography.caption2.fontSize)
                } else {
                    Eta.typography.caption1
                },
                color = style.secondaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            CopyButton(text = block.text.text, tint = style.secondaryColor)
        }
        // 代码不折行，长行横向滚动，保留缩进与对齐。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(
                    horizontal = EtaSpacing.m + EtaSpacing.xxs,
                    vertical = EtaSpacing.s + EtaSpacing.xs / 2,
                ),
        ) {
            MarkdownText(block, style.code, scope, softWrap = false)
        }
    }
}

@Composable
private fun CopyButton(text: String, tint: Color) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = rememberEtaPressScale(pressed)
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    // 代码头里的复制键保留 48dp 热区，但图标必须继承代码区的次级色，不能跟通用按钮同色。
    Box(
        modifier = Modifier
            .size(EtaDimens.touchTarget)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    @Suppress("DEPRECATION")
                    clipboard.setText(AnnotatedString(text))
                    copied = true
                },
            )
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(EtaShapes.medium)
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        EtaIcon(
            icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
            contentDescription = stringResource(if (copied) R.string.copy_copied else R.string.copy_code),
            tint = tint,
            size = EtaDimens.iconSmallButton,
        )
    }
}

// ── 引用与提示 ──────────────────────────────────────────────────────────

private val QuoteContainerShape = RoundedCornerShape(
    topStart = EtaSpacing.xs / 2,
    bottomStart = EtaSpacing.xs / 2,
    topEnd = EtaSpacing.s + EtaSpacing.xxs,
    bottomEnd = EtaSpacing.s + EtaSpacing.xxs,
)

@Composable
private fun MarkdownQuoteBlock(block: MarkdownQuote, scope: MarkdownRenderScope) {
    val style = scope.style
    val barColor = style.quoteBarColor
    val quotedScope = remember(scope) { scope.quoted() }
    // 聊天中的顶层引用常承载模型拟好的回复话术或核心摘录，采用轻底色便签容器与细边条；
    // 嵌套引用只保留细内线，避免多层底色叠加显得笨重。
    val quoteModifier = if (scope.inQuote) {
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val width = (EtaDimens.border * 2).toPx()
                drawLine(
                    color = barColor,
                    start = Offset(width / 2, width / 2),
                    end = Offset(width / 2, size.height - width / 2),
                    strokeWidth = width,
                    cap = StrokeCap.Round,
                )
            }
            .padding(start = EtaSpacing.m)
    } else {
        Modifier
            .fillMaxWidth()
            .clip(QuoteContainerShape)
            .background(style.quoteBackground)
            .drawBehind {
                drawRect(
                    color = barColor,
                    size = Size((EtaDimens.border * 2 + EtaDimens.border / 2).toPx(), size.height),
                )
            }
            .padding(
                start = EtaSpacing.m + EtaSpacing.xxs,
                end = EtaSpacing.m,
                top = EtaSpacing.s,
                bottom = EtaSpacing.s,
            )
    }
    MarkdownBlockColumn(
        blocks = block.blocks,
        scope = quotedScope,
        compact = false,
        modifier = quoteModifier,
    )
}

@Composable
private fun MarkdownAlertBlock(block: MarkdownAlert, scope: MarkdownRenderScope) {
    val accent = block.kind.accentColor()
    val fillAlpha = if (scope.style.isDark) 0.10f else 0.055f
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(EtaShapes.xlarge)
            .background(accent.copy(alpha = fillAlpha))
            .border(EtaDimens.border / 2, accent.copy(alpha = 0.20f), EtaShapes.xlarge)
            .padding(
                horizontal = EtaSpacing.m + EtaSpacing.xxs,
                vertical = EtaSpacing.s + EtaSpacing.xs / 2,
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EtaIcon(
                icon = block.kind.icon,
                contentDescription = null,
                size = EtaDimens.icon - EtaSpacing.xs / 2,
                tint = accent,
            )
            Spacer(Modifier.width(EtaSpacing.s - EtaSpacing.xxs))
            EtaText(
                text = stringResource(block.kind.label),
                style = Eta.typography.body1Strong,
                color = accent,
            )
        }
        if (block.blocks.isNotEmpty()) {
            Spacer(Modifier.height(EtaSpacing.s - EtaSpacing.xxs))
            MarkdownBlockColumn(blocks = block.blocks, scope = scope, compact = false)
        }
    }
}

private val MarkdownAlertKind.icon: ImageVector
    get() = when (this) {
        MarkdownAlertKind.Note -> Icons.Rounded.Info
        MarkdownAlertKind.Tip -> Icons.Rounded.Lightbulb
        MarkdownAlertKind.Important -> Icons.Rounded.Feedback
        MarkdownAlertKind.Warning -> Icons.Rounded.Warning
        MarkdownAlertKind.Caution -> Icons.Rounded.Report
    }

private val MarkdownAlertKind.label: Int
    get() = when (this) {
        MarkdownAlertKind.Note -> R.string.markdown_alert_note
        MarkdownAlertKind.Tip -> R.string.markdown_alert_tip
        MarkdownAlertKind.Important -> R.string.markdown_alert_important
        MarkdownAlertKind.Warning -> R.string.markdown_alert_warning
        MarkdownAlertKind.Caution -> R.string.markdown_alert_caution
    }

@Composable
private fun MarkdownAlertKind.accentColor(): Color = when (this) {
    MarkdownAlertKind.Note -> Eta.colors.brandForeground
    MarkdownAlertKind.Tip -> StatusSuccess
    MarkdownAlertKind.Important -> Eta.colors.primarySubtleForeground
    MarkdownAlertKind.Warning -> StatusWarning
    MarkdownAlertKind.Caution -> Eta.colors.destructive
}

// ── 列表 ────────────────────────────────────────────────────────────────

private fun listMarkerWidth(block: MarkdownList): Dp = if (block.ordered) {
    val digits = (block.items.lastOrNull()?.number ?: 1).toString().length
    // 单位数序号起始贴齐正文左边界，多位数按最长序号预留槽位，保证列表项正文左边缘统一。
    if (digits <= 1) EtaSpacing.xxl - EtaSpacing.xxs else EtaSpacing.m * digits
} else {
    EtaSpacing.m + EtaSpacing.xxs
}

private fun MarkdownListItem.hasStructuredContent(): Boolean =
    blocks.size > 1 || blocks.any { it !is MarkdownParagraph }

private fun listItemGap(
    previous: MarkdownListItem,
    current: MarkdownListItem,
    loose: Boolean,
    answer: Boolean,
): Dp = when {
    loose -> if (answer) EtaSpacing.s + EtaSpacing.xs / 2 else EtaSpacing.s
    previous.hasStructuredContent() || current.hasStructuredContent() ->
        if (answer) EtaSpacing.s + EtaSpacing.xxs else EtaSpacing.m - EtaSpacing.xs / 2
    else -> if (answer) EtaSpacing.s - EtaSpacing.xxs else EtaSpacing.xs
}

@Composable
private fun MarkdownListBlock(block: MarkdownList, scope: MarkdownRenderScope) {
    val depth = LocalListDepth.current
    val answer = scope.style.tone == MarkdownTone.Answer
    val markerWidth = listMarkerWidth(block)
    Column(Modifier.fillMaxWidth()) {
        block.items.forEachIndexed { index, item ->
            key(item.offset) {
                val previous = block.items.getOrNull(index - 1)
                if (previous != null) {
                    Spacer(Modifier.height(listItemGap(previous, item, block.loose, answer)))
                }
                MarkdownListItemRow(
                    item = item,
                    ordered = block.ordered,
                    loose = block.loose,
                    depth = depth,
                    markerWidth = markerWidth,
                    scope = scope,
                )
            }
        }
    }
}

@Composable
private fun MarkdownListItemRow(
    item: MarkdownListItem,
    ordered: Boolean,
    loose: Boolean,
    depth: Int,
    markerWidth: Dp,
    scope: MarkdownRenderScope,
) {
    val useBaselineAlignment = ordered && item.checked == null
    Row(Modifier.fillMaxWidth()) {
        ListMarker(item = item, ordered = ordered, depth = depth, width = markerWidth, scope = scope)
        CompositionLocalProvider(LocalListDepth provides depth + 1) {
            MarkdownBlockColumn(
                blocks = item.blocks,
                scope = scope,
                compact = !loose,
                modifier = Modifier
                    .weight(1f)
                    .then(if (useBaselineAlignment) Modifier.alignByBaseline() else Modifier),
            )
        }
    }
}

@Composable
private fun RowScope.ListMarker(
    item: MarkdownListItem,
    ordered: Boolean,
    depth: Int,
    width: Dp,
    scope: MarkdownRenderScope,
) {
    val style = scope.style
    val reveal = scope.reveal
    val firstBlock = item.blocks.firstOrNull()
    val firstLineHeightSp = if (firstBlock is MarkdownHeading) {
        style.heading(firstBlock.level).lineHeight
    } else {
        style.body.lineHeight
    }
    val topInset = if (firstBlock is MarkdownQuote && !scope.inQuote) EtaSpacing.s else EtaDimens.zero
    // 在 graphicsLayer 内读取显现进度：块开始显现只让 marker 图层更新，不触发重组。
    val visibility = Modifier.graphicsLayer {
        alpha = if (listMarkerVisible(reveal != null, item.markerRevealKey, reveal?.started?.value)) 1f else 0f
    }
    val markerModifier = visibility
        .padding(end = EtaSpacing.s - EtaSpacing.xxs)
        .widthIn(min = width)
    when {
        item.checked != null -> {
            val lineHeight = with(LocalDensity.current) { firstLineHeightSp.toDp() }
            Box(
                modifier = markerModifier
                    .padding(top = topInset)
                    .height(lineHeight),
                contentAlignment = Alignment.CenterStart,
            ) {
                EtaIcon(
                    icon = if (item.checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    contentDescription = stringResource(
                        if (item.checked) R.string.tool_status_success else R.string.subagent_status_incomplete,
                    ),
                    size = EtaDimens.icon - EtaSpacing.xs / 2,
                    tint = if (item.checked) Eta.colors.brandCompound else style.markerColor,
                )
            }
        }
        ordered -> EtaText(
            text = "${item.number}.",
            style = style.body.copy(fontWeight = FontWeight.Medium),
            color = style.markerColor,
            textAlign = TextAlign.Start,
            modifier = markerModifier.alignByBaseline(),
        )
        else -> {
            val lineHeight = with(LocalDensity.current) { firstLineHeightSp.toDp() }
            val bulletColor = style.markerColor
            val answer = style.tone == MarkdownTone.Answer
            Box(
                modifier = markerModifier
                    .padding(top = topInset)
                    .height(lineHeight)
                    .drawBehind {
                        // 自绘几何圆点替代字体自带的 "•"，跨 ColorOS / HyperOS 字库保持尺寸与视觉重心一致。
                        val diameter = (if (answer) EtaSpacing.xs + EtaSpacing.xxs / 2 else EtaSpacing.xs).toPx()
                        val center = Offset(x = diameter / 2f + EtaSpacing.xxs.toPx(), y = size.height * 0.52f)
                        when (depth % 3) {
                            0 -> drawCircle(color = bulletColor, radius = diameter / 2f, center = center)
                            1 -> drawCircle(
                                color = bulletColor,
                                radius = diameter / 2f,
                                center = center,
                                style = Stroke(width = EtaDimens.border.toPx()),
                            )
                            else -> {
                                val side = if (answer) {
                                    EtaSpacing.xs.toPx()
                                } else {
                                    EtaSpacing.xs.toPx() * 0.875f
                                }
                                drawRoundRect(
                                    color = bulletColor,
                                    topLeft = Offset(center.x - side / 2f, center.y - side / 2f),
                                    size = Size(side, side),
                                    cornerRadius = CornerRadius(EtaDimens.border.toPx()),
                                )
                            }
                        }
                    },
            )
        }
    }
}

/**
 * 流式正文里 marker 与该项第一段文字同时出现；没有文字的空项在显现期间保持隐藏，
 * 避免先冒出孤立的圆点。
 */
internal fun listMarkerVisible(
    revealActive: Boolean,
    markerKey: RevealBlockKey?,
    started: Set<RevealBlockKey>?,
): Boolean = !revealActive || (markerKey != null && started?.contains(markerKey) == true)

// ── 表格 ────────────────────────────────────────────────────────────────

/**
 * 列宽按内容自适应：每列取最宽单元格的自然宽度并限制在合理区间；总宽不足时按比例
 * 撑满可用宽度，超出时整体横向滚动。网格线与表头底色在绘制阶段按测量结果画出。
 */
@Composable
private fun MarkdownTableBlock(block: MarkdownTable, scope: MarkdownRenderScope) {
    val style = scope.style
    val bodyStyles = remember(style, block.alignments) {
        block.alignments.map { align -> style.table.copy(textAlign = align.textAlign) }
    }
    val headerStyles = remember(bodyStyles, style.strongColor) {
        bodyStyles.map { it.copy(fontWeight = FontWeight.Bold, color = style.strongColor) }
    }
    var grid by remember { mutableStateOf(TableGrid.Empty) }
    val borderColor = style.subtleBorderColor
    val rowLineColor = style.subtleBorderColor
    val columnLineColor = style.subtleBorderColor.copy(alpha = style.subtleBorderColor.alpha * 0.65f)
    val headerColor = style.tableHeaderBackground
    val columns = block.header.size
    val rows = remember(block) { listOf(block.header) + block.rows }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val availableWidth = constraints.maxWidth
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Layout(
                modifier = Modifier
                    .clip(EtaShapes.xlarge)
                    .border(EtaDimens.border / 2, borderColor, EtaShapes.xlarge)
                    .drawBehind {
                        val current = grid
                        val headerHeight = current.rowHeights.firstOrNull() ?: return@drawBehind
                        drawRect(headerColor, size = Size(size.width, headerHeight.toFloat()))
                        val stroke = (EtaDimens.border / 2).toPx()
                        var y = 0f
                        current.rowHeights.dropLast(1).forEach { height ->
                            y += height
                            drawLine(rowLineColor, Offset(0f, y), Offset(size.width, y), stroke)
                        }
                        var x = 0f
                        current.columnWidths.dropLast(1).forEach { width ->
                            x += width
                            drawLine(columnLineColor, Offset(x, 0f), Offset(x, size.height), stroke)
                        }
                    },
                content = {
                    rows.forEachIndexed { rowIndex, row ->
                        row.forEachIndexed { column, cell ->
                            MarkdownText(
                                block = cell,
                                style = if (rowIndex == 0) headerStyles[column] else bodyStyles[column],
                                scope = scope,
                                // 单元格以固定宽度测量，不需要 fill；fill 会干扰列宽的固有尺寸查询。
                                modifier = Modifier.padding(
                                    horizontal = EtaSpacing.m,
                                    vertical = EtaSpacing.s + EtaSpacing.xs / 2,
                                ),
                                maxInlineMathWidth = TableMaxColumnWidth - EtaSpacing.xxl,
                            )
                        }
                    }
                },
            ) { measurables, _ ->
                val rowCount = measurables.size / columns
                val minWidth = TableMinColumnWidth.roundToPx()
                val maxWidth = TableMaxColumnWidth.roundToPx()
                val widths = IntArray(columns) { column ->
                    (0 until rowCount).maxOf { row ->
                        measurables[row * columns + column].maxIntrinsicWidth(Constraints.Infinity)
                    }.coerceIn(minWidth, maxWidth)
                }
                val natural = widths.sum()
                if (natural in 1 until availableWidth) {
                    val extra = availableWidth - natural
                    var assigned = 0
                    for (column in 0 until columns) {
                        val share = if (column == columns - 1) {
                            extra - assigned
                        } else {
                            (extra.toLong() * widths[column] / natural).toInt()
                        }
                        widths[column] += share
                        assigned += share
                    }
                }
                val placeables = measurables.mapIndexed { index, measurable ->
                    measurable.measure(Constraints.fixedWidth(widths[index % columns]))
                }
                val heights = IntArray(rowCount) { row ->
                    (0 until columns).maxOf { column -> placeables[row * columns + column].height }
                }
                val next = TableGrid(widths.toList(), heights.toList())
                if (next != grid) grid = next
                layout(widths.sum(), heights.sum()) {
                    var y = 0
                    for (row in 0 until rowCount) {
                        var x = 0
                        for (column in 0 until columns) {
                            placeables[row * columns + column].place(x, y)
                            x += widths[column]
                        }
                        y += heights[row]
                    }
                }
            }
        }
    }
}

/** 测量结果供绘制阶段画网格；只在绘制中读取，写入不会引起重组。 */
@Immutable
private data class TableGrid(val columnWidths: List<Int>, val rowHeights: List<Int>) {
    companion object {
        val Empty = TableGrid(emptyList(), emptyList())
    }
}

private val MarkdownColumnAlign.textAlign: TextAlign
    get() = when (this) {
        MarkdownColumnAlign.Start -> TextAlign.Start
        MarkdownColumnAlign.Center -> TextAlign.Center
        MarkdownColumnAlign.End -> TextAlign.End
    }

private val TableMinColumnWidth = EtaSpacing.xxxl * 2 + EtaSpacing.s
private val TableMaxColumnWidth = EtaSpacing.xxxl * 8 + EtaSpacing.s
