package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/** shadcn 的 text/link 按钮；Fluent 的 32dp 视觉高度 + 48dp 触控热区。 */
@Composable
fun EtaTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    leadingIcon: ImageVector? = null,
    textStyle: TextStyle = Eta.typography.button,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val motionEnabled = rememberEtaMotionEnabled()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled && motionEnabled) 0.96f else 1f,
        animationSpec = EtaMotion.snappy(),
        label = "eta_text_button_press",
    )
    val contentColor = when {
        !enabled -> colors.disabled
        destructive -> colors.destructive
        else -> colors.brandForeground
    }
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
                // 缩放放在 clickable 之后的内层视觉上：热区保持 48dp，不跟着缩。
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                .heightIn(min = EtaDimens.controlHeight)
                .clip(EtaShapes.medium)
                .background(
                    if (pressed && enabled) {
                        colors.foreground.copy(alpha = EtaAlpha.pressed)
                    } else {
                        Color.Transparent
                    },
                )
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xs),
        ) {
            if (leadingIcon != null) {
                EtaIcon(
                    icon = leadingIcon,
                    tint = contentColor,
                    size = EtaDimens.iconSmall,
                )
            }
            EtaText(
                text = text,
                style = textStyle,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}
