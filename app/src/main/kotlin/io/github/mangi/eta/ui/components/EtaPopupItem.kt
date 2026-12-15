package io.github.mangi.eta.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixIndication

/**
 * 溢出菜单里支持长按的菜单项。
 *
 * Miuix 的 `GlassPopupItem` 内部用 `selectable` 抢手势，外层再挂长按检测会被判定成
 * 已消费事件，长按永远不触发。这里按它的公开尺寸与主题重画同样的行，改用
 * `combinedClickable` 同时承担点按与长按；尺寸常量全部取自 `GlassPopupDefaults`，
 * 所以和其它菜单项排在一起看不出差别。
 *
 * 长按先给一次触觉反馈再回调，让「按住 = 停止」在手指底下就有回应。
 *
 * [summary] 是可选第二行（一般不用：多行会让菜单比其它项高出一截）；
 * [running] 为真时行尾显示绿色呼吸灯圆点，代替整句「运行中」——
 * 状态要看得见，但不能占一行、也不能三项各写一遍。
 */
@Composable
internal fun EtaPopupItem(
    text: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    summary: String? = null,
    running: Boolean = false,
    enabled: Boolean = true,
    contentColor: Color = MiuixTheme.colorScheme.onSurfaceContainer,
    summaryColor: Color = MiuixTheme.colorScheme.onSurfaceContainerVariant,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val pressedColor = GlassPopupDefaults.itemPressedColor()
    val color = if (enabled) contentColor else contentColor.copy(alpha = 0.4f)
    val itemShape = remember { RoundedCornerShape(GlassPopupDefaults.ItemPressRadius) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = GlassPopupDefaults.ItemMinHeight)
            .padding(horizontal = GlassPopupDefaults.ItemPressInset)
            .clip(itemShape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = MiuixIndication(
                    color = pressedColor.copy(alpha = 1f),
                    pressAlpha = pressedColor.alpha,
                ),
                enabled = enabled,
                onLongClick = onLongClick?.let { action ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        action()
                    }
                },
                onClick = onClick,
            )
            .padding(
                horizontal = GlassPopupDefaults.ItemPaddingHorizontal - GlassPopupDefaults.ItemPressInset,
                vertical = GlassPopupDefaults.ItemPaddingVertical,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier
                    .padding(end = GlassPopupDefaults.ItemIconGap)
                    .size(
                        width = maxOf(GlassPopupDefaults.ItemIconSize, icon.defaultWidth),
                        height = maxOf(GlassPopupDefaults.ItemIconSize, icon.defaultHeight),
                    ),
                tint = color,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = text,
                fontSize = MiuixTheme.textStyles.body1.fontSize,
                fontWeight = FontWeight.Medium,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary != null) {
                Text(
                    text = summary,
                    style = MiuixTheme.textStyles.body2,
                    color = summaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (running) {
            // 绿色 = 正在运行，沿用项目里的语义色，不新造颜色。
            RunningDot(color = StatusSuccess)
        }
    }
}

/**
 * 运行状态呼吸灯。
 *
 * 只在菜单展开时存在，收起即随组合销毁，不占后台资源。
 * 节奏取 1.8s：再快像「加载中」，再慢像「卡住」。
 * 圆点本身是装饰，状态由调用方的菜单项语义承担，读屏不会念出一颗孤立的点。
 * 颜色取 [StatusSuccess]：绿色即「在跑」，与项目其它状态标记同一套语义色。
 */
@Composable
private fun RunningDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "running-dot")
    val pulse = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "running-dot-pulse",
    )
    Box(
        modifier = Modifier
            .padding(start = GlassPopupDefaults.ItemIconGap)
            .size(6.dp)
            .scale(0.85f + 0.30f * pulse.value)
            .graphicsLayer { alpha = 0.35f + 0.65f * pulse.value }
            .clip(CircleShape)
            .background(color)
            .semantics { contentDescription = "" },
    )
}
