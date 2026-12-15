package io.github.mangi.eta.ui.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
 * [summary] 用来交代当前状态（运行中 / 未运行）：光靠长按去试，用户不知道按下去会怎样。
 */
@Composable
internal fun EtaPopupItem(
    text: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    summary: String? = null,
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
    }
}
