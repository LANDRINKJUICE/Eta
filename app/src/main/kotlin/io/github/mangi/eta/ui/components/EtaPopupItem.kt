package io.github.mangi.eta.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import io.github.mangi.eta.ui.design.components.EtaText

/**
 * 溢出菜单里支持长按的菜单项。
 *
 * 使用 combinedClickable 同时承担点按与长按，状态行高、圆角、图标与间距全部取自 Eta token，
 * 与同组普通菜单项保持一套骨架。长按先给一次触觉反馈再回调，让「按住 = 停止」在手指底下就有回应。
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
    contentColor: Color = Eta.colors.foreground,
    summaryColor: Color = Eta.colors.mutedForeground,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val pressScale = rememberEtaPressScale(pressed, enabled)
    val haptics = LocalHapticFeedback.current
    val colors = Eta.colors
    val color = if (enabled) contentColor else colors.disabled
    val summaryInk = if (enabled) summaryColor else colors.disabled
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = enabled,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = EtaDimens.touchTarget)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onLongClick = onLongClick?.let { action ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        action()
                    }
                },
                onClick = onClick,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 缩放/底色/焦点环放到内层节点：外层 combinedClickable 的命中区不缩。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = EtaDimens.touchTarget)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(EtaShapes.medium)
                .background(background)
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                EtaIcon(
                    icon = icon,
                    contentDescription = null,
                    modifier = Modifier.padding(end = EtaSpacing.m),
                    tint = color,
                    size = EtaDimens.icon,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                EtaText(
                    text = text,
                    style = Eta.typography.body1,
                    color = color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (summary != null) {
                    EtaText(
                        text = summary,
                        style = Eta.typography.caption1,
                        color = summaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (running) {
                RunningDot(color = StatusSuccess)
            }
        }
    }
}

/** 运行中的呼吸灯。状态由菜单项语义承担，圆点只是装饰，不单独朗读。 */
@Composable
private fun RunningDot(color: Color) {
    val transition = rememberInfiniteTransition(label = "running-dot")
    val pulse = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_800, easing = EtaMotion.ease),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "running-dot-pulse",
    )
    Box(
        modifier = Modifier
            .padding(start = EtaSpacing.m)
            .size(EtaSpacing.s - EtaSpacing.xxs)
            // 缩放与透明度一起放在图层里读动画值：用 Modifier.scale 会在组合期取值，圆点每帧重组。
            .graphicsLayer {
                val scale = 0.85f + 0.30f * pulse.value
                scaleX = scale
                scaleY = scale
                alpha = 0.35f + 0.65f * pulse.value
            }
            .clip(EtaShapes.full)
            .background(color)
            .semantics { contentDescription = "" },
    )
}
