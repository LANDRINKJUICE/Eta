package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.EtaMotion

/** shadcn Toggle/Chip 形态：视觉 32dp，外层保留 48dp 触控热区。 */
@Composable
fun EtaChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val motionEnabled = rememberEtaMotionEnabled()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled && motionEnabled) 0.96f else 1f,
        animationSpec = EtaMotion.snappy(),
        label = "eta_chip_press",
    )
    val restingBackground = when {
        !enabled -> colors.disabledBackground
        selected -> colors.primarySubtle
        else -> colors.secondary
    }
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = restingBackground,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = enabled,
    )
    // 选中切换是状态过渡不是按压：底色已有过渡，描边/文字直跳会看着像闪一下。
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> colors.disabledBorder
            selected -> colors.ring
            else -> colors.border
        },
        animationSpec = tween(
            durationMillis = etaMotionMs(EtaMotion.colorMs),
            easing = EtaMotion.easeOut,
        ),
        label = "eta_chip_border",
    )
    val textColor by animateColorAsState(
        targetValue = when {
            !enabled -> colors.disabled
            selected -> colors.primarySubtleForeground
            else -> colors.secondaryForeground
        },
        animationSpec = tween(
            durationMillis = etaMotionMs(EtaMotion.colorMs),
            easing = EtaMotion.easeOut,
        ),
        label = "eta_chip_text",
    )
    Box(
        modifier = modifier
            .heightIn(min = EtaDimens.touchTarget)
            .widthIn(min = EtaDimens.touchTarget)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                // 缩放放在 clickable 之后的内层视觉上：48dp 热区不跟着缩。
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                .heightIn(min = EtaDimens.controlHeight)
                .clip(EtaShapes.full)
                .background(background)
                .border(
                    EtaDimens.border,
                    borderColor,
                    EtaShapes.full,
                )
                .then(Modifier.etaFocusRing(focused, EtaShapes.full))
                .padding(horizontal = EtaSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaText(
                text = text,
                style = Eta.typography.caption1Strong,
                color = textColor,
                maxLines = 1,
            )
        }
    }
}
