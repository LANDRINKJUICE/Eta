package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/** 分组卡片：shadcn Card 的实底 + 1px 发丝描边，不加玻璃也不加厚阴影（列表里堆阴影会显脏）。 */
@Composable
fun EtaCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Eta.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(EtaShapes.large)
            .background(colors.card)
            .border(EtaDimens.border, colors.border, EtaShapes.large),
        content = content,
    )
}

/**
 * 把一张 [EtaCard] 的多行内容拆成 LazyColumn 的逐行 item：首帧只组合视口内的行，
 * 外观与 [EtaCard] 对齐（同一圆角、1dp 外描边与 card 底色；行间不画分隔线）。
 *
 * 卡片外边距经 [modifier] 作用于每一行，[bottomPadding] 只落在最后一行，
 * 与整卡 `.padding(horizontal = …).padding(bottom = …)` 的视觉效果一致。
 */
fun LazyListScope.etaCardRowItems(
    count: Int,
    key: (index: Int) -> Any,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = EtaDimens.zero,
    contentType: Any = "eta_card_row",
    rowContent: @Composable (index: Int) -> Unit,
) {
    items(count = count, key = key, contentType = { contentType }) { index ->
        val isFirst = index == 0
        val isLast = index == count - 1
        val shape: Shape = remember(isFirst, isLast) {
            val corner = EtaShapes.large.topStart
            val zeroCorner = CornerSize(EtaDimens.zero)
            when {
                isFirst && isLast -> EtaShapes.large
                isFirst -> RoundedCornerShape(
                    topStart = corner,
                    topEnd = corner,
                    bottomEnd = zeroCorner,
                    bottomStart = zeroCorner,
                )
                isLast -> RoundedCornerShape(
                    topStart = zeroCorner,
                    topEnd = zeroCorner,
                    bottomEnd = corner,
                    bottomStart = corner,
                )
                else -> RectangleShape
            }
        }
        val colors = Eta.colors
        Column(
            modifier = modifier
                .then(if (isLast) Modifier.padding(bottom = bottomPadding) else Modifier)
                .fillMaxWidth()
                .clip(shape)
                .drawBehind {
                    drawOutline(
                        outline = shape.createOutline(size, layoutDirection, this),
                        color = colors.card,
                    )
                    val stroke = EtaDimens.border.toPx()
                    val inner = Size(size.width - stroke, size.height - stroke)
                    val outline = etaCardRowBorderPath(
                        size = inner,
                        radius = EtaShapes.large.topStart.toPx(size, this) - stroke / 2f,
                        top = isFirst,
                        bottom = isLast,
                    )
                    translate(stroke / 2f, stroke / 2f) {
                        drawPath(outline, color = colors.border, style = Stroke(width = stroke))
                    }
                },
        ) {
            rowContent(index)
        }
    }
}

/** 只含卡片外轮廓的描边：左右竖边恒在，上/下边只在首/末行，避免行间横线。 */
private fun etaCardRowBorderPath(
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
            // 抬笔到右上角，别从左上角斜拉一条线。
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

@Composable
private fun EtaItemLayout(
    title: String,
    summary: String?,
    enabled: Boolean,
    pressed: Boolean,
    focused: Boolean,
    modifier: Modifier = Modifier,
    startAction: (@Composable () -> Unit)? = null,
    endActions: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = Eta.colors
    val pressScale = rememberEtaPressScale(pressed, enabled)
    // 按压底色走 150ms 过渡，和按钮/菜单行同一节奏，不瞬变。
    val pressedBackground = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = enabled,
    )
    Row(
        modifier = modifier
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 调用方把 clickable/toggleable 挂在外层；缩放/底色留内层，只缩视觉、不缩热区。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .background(pressedBackground)
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                .heightIn(
                    min = if (summary != null) EtaDimens.itemMinHeightTwoLine else EtaDimens.itemMinHeight,
                )
                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (startAction != null) startAction()
            Column(modifier = Modifier.weight(1f)) {
                EtaText(
                    text = title,
                    style = Eta.typography.body1Strong,
                    color = if (enabled) colors.foreground else colors.disabled,
                    maxLines = 2,
                )
                if (summary != null) {
                    EtaText(
                        text = summary,
                        style = Eta.typography.caption1,
                        color = colors.mutedForeground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = EtaSpacing.xxs),
                    )
                }
            }
            if (endActions != null) {
                Box(modifier = Modifier.padding(start = EtaSpacing.s)) {
                    endActions()
                }
            }
            if (trailing != null) {
                Box(modifier = Modifier.padding(start = EtaSpacing.s)) {
                    trailing()
                }
            }
        }
    }
}

@Composable
fun EtaNavItem(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    endActions: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    EtaItemLayout(
        title = title,
        summary = summary,
        enabled = enabled,
        pressed = pressed,
        focused = focused,
        modifier = modifier.clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = onClick,
        ),
        startAction = startAction,
        endActions = endActions,
        trailing = {
            EtaIcon(
                icon = Icons.Rounded.ChevronRight,
                tint = if (enabled) Eta.colors.mutedForeground else Eta.colors.disabled,
                size = EtaDimens.iconSmall,
            )
        },
    )
}

/**
 * 带主操作的 Hero 行：标题/说明之外的区域交给调用方，登录态切换与"恢复默认"都落在这里。
 *
 * 点击行本身与点击行尾的开关/按钮是两件事：前者导航，后者改变状态。
 * 两个可点击区域分开挂，避免一个动作吞掉另一个。
 */
@Composable
fun EtaHeroCard(
    title: String,
    summary: String?,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    switchLabel: String? = null,
    switchChecked: Boolean = false,
    switchEnabled: Boolean = true,
    onSwitchChange: ((Boolean) -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val switchInteraction = remember { MutableInteractionSource() }
    val switchPressed by switchInteraction.collectIsPressedAsState()
    val switchScale = rememberEtaPressScale(switchPressed, switchEnabled)
    val rowModifier = if (onClick != null) {
        modifier.clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        modifier
    }
    EtaItemLayout(
        title = title,
        summary = summary,
        enabled = true,
        pressed = onClick != null && pressed,
        focused = onClick != null && focused,
        modifier = rowModifier,
        startAction = {
            Box(modifier = Modifier.padding(end = EtaSpacing.m)) {
                EtaIcon(
                    icon = icon,
                    tint = Eta.colors.foreground,
                    size = EtaSpacing.xxxl,
                )
            }
        },
        endActions = {
            when {
                actionText != null && onAction != null -> {
                    val label = actionText
                    val click = onAction
                    EtaTextButton(text = label, onClick = click)
                }
                onSwitchChange != null -> {
                    val toggle = onSwitchChange
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (switchLabel != null) {
                            EtaText(
                                text = switchLabel,
                                style = Eta.typography.caption1,
                                color = Eta.colors.mutedForeground,
                            )
                            Spacer(modifier = Modifier.width(EtaSpacing.s))
                        }
                        Box(
                            modifier = Modifier
                                .toggleable(
                                    value = switchChecked,
                                    interactionSource = switchInteraction,
                                    indication = null,
                                    enabled = switchEnabled,
                                    role = Role.Switch,
                                    onValueChange = toggle,
                                )
                                .heightIn(min = EtaDimens.touchTarget),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier.graphicsLayer {
                                    scaleX = switchScale
                                    scaleY = switchScale
                                },
                            ) {
                                EtaSwitchIndicator(checked = switchChecked, enabled = switchEnabled)
                            }
                        }
                    }
                }
            }
        },
    )
}

@Composable
fun EtaSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    endActions: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val haptics = LocalHapticFeedback.current
    EtaItemLayout(
        title = title,
        summary = summary,
        enabled = enabled,
        pressed = pressed,
        focused = focused,
        modifier = modifier.toggleable(
            value = checked,
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = { value ->
                // 只在值真的变化时给一次确认触觉；重复点已选中的项不震。
                if (value != checked) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onCheckedChange(value)
            },
        ),
        startAction = startAction,
        endActions = endActions,
        trailing = {
            EtaSwitchIndicator(checked = checked, enabled = enabled)
        },
    )
}

@Composable
fun EtaInfoItem(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    endActions: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val resolvedModifier = if (onClick != null) {
        modifier.clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = onClick,
        )
    } else {
        modifier
    }
    EtaItemLayout(
        title = title,
        summary = summary,
        enabled = enabled,
        pressed = onClick != null && pressed,
        focused = onClick != null && focused,
        modifier = resolvedModifier,
        startAction = startAction,
        endActions = endActions,
    )
}

@Composable
fun EtaDropdownItem(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val selectedLabel = items.getOrNull(selectedIndex).orEmpty()
    Box(modifier = modifier) {
        EtaItemLayout(
            title = title,
            summary = summary,
            enabled = enabled,
            pressed = pressed,
            focused = focused,
            modifier = Modifier.clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && items.isNotEmpty(),
                role = Role.Button,
                onClick = { expanded = true },
            ),
            startAction = startAction,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (selectedLabel.isNotEmpty()) {
                        EtaText(
                            text = selectedLabel,
                            style = Eta.typography.caption1,
                            color = Eta.colors.mutedForeground,
                            maxLines = 1,
                            modifier = Modifier.widthIn(max = EtaDimens.dropdownValueMaxWidth),
                        )
                        Spacer(modifier = Modifier.width(EtaSpacing.xs))
                    }
                    EtaIcon(
                        icon = Icons.Rounded.ExpandMore,
                        tint = if (enabled) Eta.colors.mutedForeground else Eta.colors.disabled,
                        size = EtaDimens.iconSmall,
                    )
                }
            },
        )
        EtaSelectDialog(
            title = title,
            items = items,
            selectedIndex = selectedIndex,
            show = expanded,
            onSelect = { index ->
                expanded = false
                onSelectedIndexChange(index)
            },
            onDismiss = { expanded = false },
        )
    }
}

@Composable
fun EtaSwitchIndicator(
    checked: Boolean,
    enabled: Boolean = true,
) {
    val colors = Eta.colors
    val motionEnabled = rememberEtaMotionEnabled()
    val trackColor = animateColorAsState(
        targetValue = when {
            !enabled -> colors.disabledBackground
            checked -> colors.brandCompound
            else -> Color.Transparent
        },
        animationSpec = tween(
            durationMillis = etaMotionMs(EtaMotion.fast),
            easing = EtaMotion.easeOut,
        ),
    )
    val thumbColor = animateColorAsState(
        targetValue = when {
            !enabled -> colors.disabled
            checked -> colors.onCompound
            else -> colors.mutedForeground
        },
        animationSpec = tween(
            durationMillis = etaMotionMs(EtaMotion.fast),
            easing = EtaMotion.easeOut,
        ),
    )
    val offset = animateDpAsState(
        targetValue = if (checked) EtaDimens.switchTravel else EtaDimens.zero,
        animationSpec = if (motionEnabled) EtaMotion.snappy() else tween(0),
        label = "eta_switch_thumb",
    )
    val borderColor = when {
        !enabled -> colors.disabledBorder
        checked -> colors.brandCompound
        else -> colors.mutedForeground
    }
    // 动画值只在 draw/offset 阶段读取，开关过渡不再触发逐帧重组。
    Box(
        modifier = Modifier
            .size(width = EtaDimens.switchWidth, height = EtaDimens.switchHeight)
            .clip(EtaShapes.full)
            .drawBehind {
                val outline = EtaShapes.full.createOutline(size, layoutDirection, this)
                drawOutline(outline, color = trackColor.value)
            }
            .border(EtaDimens.border, borderColor, EtaShapes.full),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(EtaDimens.border),
        ) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(offset.value.roundToPx(), 0) }
                    .size(EtaDimens.switchThumb)
                    .clip(EtaShapes.full)
                    .drawBehind {
                        val outline = EtaShapes.full.createOutline(size, layoutDirection, this)
                        drawOutline(outline, color = thumbColor.value)
                    },
            )
        }
    }
}
