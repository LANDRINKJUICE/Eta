package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

enum class EtaButtonVariant {
    Primary,
    Secondary,
    Outline,
    Ghost,
    Destructive,
}

/**
 * shadcn Button 解剖：36dp 视觉高、8dp 圆角、14/500 文字、48dp 触控热区。
 * Primary 黑底白字；Secondary 灰底；Outline 白底描边；Ghost 透明；Destructive 红底白字。
 */
@Composable
fun EtaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: EtaButtonVariant = EtaButtonVariant.Primary,
    enabled: Boolean = true,
    fillWidth: Boolean = false,
    loading: Boolean = false,
    loadingText: String? = null,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val motionEnabled = rememberEtaMotionEnabled()
    val interactive = enabled && !loading
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && interactive && motionEnabled) 0.97f else 1f,
        animationSpec = EtaMotion.snappy(),
        label = "eta_button_press",
    )
    val restingBackground = when {
        loading || !enabled -> colors.disabledBackground
        variant == EtaButtonVariant.Primary -> colors.primary
        variant == EtaButtonVariant.Secondary -> colors.secondary
        variant == EtaButtonVariant.Outline -> colors.card
        variant == EtaButtonVariant.Ghost -> colors.card.copy(alpha = 0f)
        else -> colors.destructive
    }
    val pressedBackground = when {
        loading || !enabled -> colors.disabledBackground
        variant == EtaButtonVariant.Primary -> colors.primaryPressed
        variant == EtaButtonVariant.Secondary -> colors.secondaryPressed
        variant == EtaButtonVariant.Outline -> colors.accent
        variant == EtaButtonVariant.Ghost -> colors.accent
        else -> colors.destructive.copy(alpha = 0.88f)
    }
    // 按压底色走 150ms 过渡，不瞬变。
    val background = rememberEtaPressedColor(
        pressed = pressed && interactive,
        resting = restingBackground,
        pressedColor = pressedBackground,
        enabled = interactive,
    )
    val borderColor = when {
        !enabled || loading -> colors.disabledBorder
        variant == EtaButtonVariant.Outline -> colors.outlineBorder
        else -> colors.card.copy(alpha = 0f)
    }
    val contentColor = when {
        !enabled -> colors.disabled
        loading -> colors.mutedForeground
        variant == EtaButtonVariant.Primary -> colors.primaryForeground
        variant == EtaButtonVariant.Secondary -> colors.secondaryForeground
        variant == EtaButtonVariant.Outline -> colors.foreground
        variant == EtaButtonVariant.Ghost -> colors.foreground
        else -> colors.destructiveForeground
    }
    Box(
        modifier = modifier
            .heightIn(min = EtaDimens.touchTarget)
            .widthIn(min = EtaDimens.touchTarget)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = interactive,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = EtaDimens.controlHeight + EtaSpacing.xs)
                // 缩放放在内层视觉上，热区保持 48dp 不跟着缩（缩热区会让边缘点击落空）。
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                .clip(EtaShapes.medium)
                .background(background)
                .border(EtaDimens.border, borderColor, EtaShapes.medium)
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                EtaProgressIndicator(
                    size = EtaDimens.iconSmallButton,
                    color = contentColor,
                )
                if (loadingText != null) {
                    Spacer(modifier = Modifier.width(EtaSpacing.s))
                    EtaText(
                        text = loadingText,
                        style = Eta.typography.button,
                        color = contentColor,
                        maxLines = 1,
                    )
                }
            } else {
                EtaText(
                    text = text,
                    style = Eta.typography.button,
                    color = contentColor,
                    maxLines = 1,
                )
            }
        }
    }
}
